# ==========================================================
#  td.sc — Tower Defense Ultra HD v6 (ScriptCraft 0.8.3)
#          6 уникальных HD-карт (включая Хроно-Нексус с ТЕЛЕПОРТАТОРАМИ мобов!)
#          9 умных башен: ПРИОРИТЕТЫ ЦЕЛЕЙ [T] + РАЗВИЛКА ЭВОЛЮЦИЙ ✦5А / ✦5Б (18 веток!)
#          Бесконечный режим (Endless ∞) | Радар следующей волны в HUD
#          GUI Зал Славы (3D-подиум Топ-3 + Топ-12) и GUI Энциклопедия (Башни и Бестиарий)
#          16 видов противников 64x64 HD | Кооп 1..4 игрока | 60 FPS Tween
# ==========================================================

on load:
	clear {-td-active::*}
	clear {-td-host::*}
	clear {-td-team::*}
	clear {-td-online::*}
	clear {-td-inv::*}
	clear {-td-reconn::*}

on quit:
	TdOnLeave(player)

on screen close "Tower Defense":
	TdOnLeave(player)

command /td [text] [player]:
	if arg-1 is not set:
		TdOpenMenu(player)
		stop
	if arg-1 is "top" or "leaderboard":
		TdOpenTopGui(player)
		stop
	if arg-1 is "wiki" or "help" or "info":
		TdOpenWikiGui(player, 1, 1)
		stop
	if arg-1 is "coop" or "invite":
		if arg-2 is not set:
			send "&eИспользование: &f/td coop <ник_игрока> &7(до 4 игроков!)" to player
			stop
		if arg-2 is player:
			send "&cНельзя пригласить самого себя!" to player
			stop
		if {-td-team::%player%::*} is empty:
			add %player% to {-td-team::%player%::*}
		set {-cnt} to size of {-td-team::%player%::*}
		if {-cnt} >= 4:
			send "&cВ команде уже максимум (4 игрока)!" to player
			stop
		set {-td-inv::%arg-2%} to %player%
		send "&aПриглашение отправлено игроку &f%arg-2%&a! Когда все войдут — жмите &e▶ ИГРАТЬ&a." to player
		send "&6[Tower Defense] &e%player% &fприглашает вас в кооп (до 4 игроков)! Напишите &a/td join" to arg-2
		play sound entity.experience_orb.pickup to arg-2 with volume 0.7 pitch 1.3
		TdOpenMenu(player)
		stop
	if arg-1 is "join" or "accept" or "reconnect" or "rejoin":
		if {-td-reconn::%player%} is set:
			set {-rh} to {-td-reconn::%player%}
			if {-rh} is online and {-td-active::%{-rh}%} is 1:
				delete {-td-reconn::%player%}
				TdReconnect({-rh}, player)
				stop
			delete {-td-reconn::%player%}
		if {-td-inv::%player%} is not set:
			send "&cУ вас нет активных приглашений или кооп-игры для переподключения." to player
			stop
		set {-host} to {-td-inv::%player%}
		delete {-td-inv::%player%}
		if {-host} is not online:
			send "&cХост %{-host}% не в сети!" to player
			stop
		if {-td-team::%{-host}%::*} is empty:
			add {-host} to {-td-team::%{-host}%::*}
		if {-td-team::%{-host}%::*} does not contain %player%:
			if size of {-td-team::%{-host}%::*} >= 4:
				send "&cКоманда уже полная (4/4)!" to player
				stop
			add %player% to {-td-team::%{-host}%::*}
		if {-td-active::%{-host}%} is 1:
			TdReconnect({-host}, player)
			stop
		set {-members} to join {-td-team::%{-host}%::*} with ", "
		send "&aВы в команде с &e%{-members}%&a! Ждите старта от хоста &f%{-host}%" to player
		send "&a%player% присоединился! Команда: &e%{-members}% &7— жмите ▶ ИГРАТЬ в /td!" to {-host}
		play sound entity.player.levelup to {-host} with volume 0.5 pitch 1.4
		TdRefreshMenuInfo({-host})
		stop
	TdOpenMenu(player)

# --- Горячие клавиши (1..9 башни, T — цель, X — продать, E — бесконечный, Space — волна/скорость) ---

on key 1 in screen "Tower Defense":
	TdSelectTool(player, 1)

on key 2 in screen "Tower Defense":
	TdSelectTool(player, 2)

on key 3 in screen "Tower Defense":
	TdSelectTool(player, 3)

on key 4 in screen "Tower Defense":
	TdSelectTool(player, 4)

on key 5 in screen "Tower Defense":
	TdSelectTool(player, 5)

on key 6 in screen "Tower Defense":
	TdSelectTool(player, 6)

on key 7 in screen "Tower Defense":
	TdSelectTool(player, 7)

on key 8 in screen "Tower Defense":
	TdSelectTool(player, 8)

on key 9 in screen "Tower Defense":
	TdSelectTool(player, 9)

on key c in screen "Tower Defense":
	TdToggleCursorKey(player)

on key t in screen "Tower Defense":
	TdTogglePrioMode(player)

on key x in screen "Tower Defense":
	TdToggleSell(player)

on key e in screen "Tower Defense":
	TdContinueEndless(player)

on key space in screen "Tower Defense":
	TdWaveOrSpeed(player)

on key r in screen "Tower Defense":
	TdRestartCurrent(player)

on key m in screen "Tower Defense":
	TdOpenMenu(player)

on toggle "autowave":
	set {-g} to {-td-host::%player%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	if %value% is "true":
		set {-td-auto::%{-g}%} to 1
		TdLog({-g}, "&a⚙ Авто-волна: ВКЛ")
	else:
		set {-td-auto::%{-g}%} to 0
		TdLog({-g}, "&7⚙ Авто-волна: ВЫКЛ")

on toggle "cursortog":
	set {-g} to {-td-host::%player%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	if %value% is "true":
		set {-td-cur-on::%player%} to 1
		if {-td-tool::%player%} > 0 or {-td-sell::%player%} is 1 or {-td-prio-m::%player%} is 1:
			show screen element "cursor_icon" to player
		set text of screen element "status_txt" for player to "&bИконка инструмента у курсора включена &8(C — переключить)"
	else:
		set {-td-cur-on::%player%} to 0
		hide screen element "cursor_icon" from player
		set text of screen element "status_txt" for player to "&7Иконка инструмента у курсора скрыта &8(C — вернуть)"

function TdToggleCursorKey(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	if {-td-cur-on::%p%} is 0:
		set {-td-cur-on::%p%} to 1
		set value of screen element "cursortog" for p to true
		if {-td-tool::%p%} > 0 or {-td-sell::%p%} is 1 or {-td-prio-m::%p%} is 1:
			show screen element "cursor_icon" to p
		set text of screen element "status_txt" for p to "&bИконка инструмента у курсора включена"
	else:
		set {-td-cur-on::%p%} to 0
		set value of screen element "cursortog" for p to false
		hide screen element "cursor_icon" from p
		set text of screen element "status_txt" for p to "&7Иконка инструмента у курсора выключена"
	play sound ui.button.click to p with volume 0.35 pitch 1.4

# --- Игровой цикл (x1 = 5 тиков/сек + 4-tick 60 FPS tween; x2 = 10 тиков/сек + 2-tick 60 FPS tween) ---

every 2 ticks:
	loop all players:
		if {-td-active::%loop-player%} is 1:
			set {-run} to 1
			if {-td-speed::%loop-player%} is 1 or {-td-in-wave::%loop-player%} is 0:
				add 1 to {-td-sub::%loop-player%}
				if {-td-sub::%loop-player%} < 2:
					set {-run} to 0
				else:
					set {-td-sub::%loop-player%} to 0
			if {-run} is 1:
				clear {-td-online::%loop-player%::*}
				loop {-td-team::%loop-player%::*}:
					set {-tp} to %loop-value%
					if {-tp} is online and {-tp} has screen "Tower Defense" open:
						add {-tp} to {-td-online::%loop-player%::*}
				if size of {-td-online::%loop-player%::*} > 0:
					TdTick(loop-player)
				else:
					delete {-td-active::%loop-player%}
					delete {-td-over::%loop-player%}

function TdOnLeave(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		stop
	remove %p% from {-td-online::%{-g}%::*}
	set {-pcnt} to size of {-td-team::%{-g}%::*}
	if {-pcnt} <= 1:
		delete {-td-active::%{-g}%}
		delete {-td-over::%{-g}%}
		delete {-td-host::%p%}
		clear {-td-team::%{-g}%::*}
		clear {-td-online::%{-g}%::*}
		stop
	if {-td-active::%{-g}%} is 1 and {-td-over::%{-g}%} is 0:
		if {-td-reconn::%p%} is not set:
			set {-td-reconn::%p%} to {-g}
			if p is online:
				send "&e[TD Кооп] &7Вы вышли из окна игры. Вернуться обратно: &a/td join" to p
			if size of {-td-online::%{-g}%::*} > 0:
				TdLog({-g}, "&e↩ %p% вышел")

function TdReconnect(g: player, p: player):
	set {-m} to {-td-map::%g%}
	if {-td-team::%g%::*} does not contain %p%:
		add %p% to {-td-team::%g%::*}
	if {-td-online::%g%::*} does not contain %p%:
		add %p% to {-td-online::%g%::*}
	set {-td-host::%p%} to %g%
	if {-td-gold::%p%} is not set:
		set {-td-gold::%p%} to 120
	set {-td-tool::%p%} to 0
	set {-td-sell::%p%} to 0
	set {-td-prio-m::%p%} to 0
	set {-td-evo-tid::%p%} to 0
	set {-td-cur-on::%p%} to 1
	if {-m} is 1:
		TdOpenMap1(p)
	else if {-m} is 2:
		TdOpenMap2(p)
	else if {-m} is 3:
		TdOpenMap3(p)
	else if {-m} is 4:
		TdOpenMap4(p)
	else if {-m} is 5:
		TdOpenMap5(p)
	else:
		TdOpenMap6(p)
	set {-tmax} to {-td-tmax::%g%}
	if {-tmax} > 0:
		loop {-tmax} times:
			set {-ti} to %loop-number%
			if {-td-ta::%g%::%{-ti}%} is 1:
				TdSyncTowerVisual(g, {-ti})
	loop 12 times:
		set {-ei} to %loop-number%
		if {-td-ea::%g%::%{-ei}%} is 1:
			set {-ex} to {-td-ex::%g%::%{-ei}%}
			set {-ey} to {-td-ey::%g%::%{-ei}%}
			set image of screen element "e%{-ei}%" for p to {-td-etex::%g%::%{-ei}%}
			set position of screen element "e%{-ei}%" for p to {-ex} {-ey}
			show screen element "e%{-ei}%" to p
			set {-hy} to {-ey} - 11
			if {-td-eboss::%g%::%{-ei}%} is 1:
				set {-hy} to {-ey} - 16
				set max of screen bar "boss_bar" for p to {-td-emhp::%g%::%{-ei}%}
				set value of screen bar "boss_bar" for p to {-td-ehp::%g%::%{-ei}%}
				show screen element "boss_bar" to p
			set max of screen bar "ehp%{-ei}%" for p to {-td-emhp::%g%::%{-ei}%}
			set value of screen bar "ehp%{-ei}%" for p to {-td-ehp::%g%::%{-ei}%}
			set position of screen element "ehp%{-ei}%" for p to {-ex} {-hy}
			show screen element "ehp%{-ei}%" to p
	TdSyncHud(g)
	TdLog(g, "&a↪ %p% в игре!")
	play sound entity.player.levelup to p with volume 0.5 pitch 1.3

# ==========================================================
#  ХЕЛПЕРЫ СИНХРОНИЗАЦИИ, РАДАРА ВОЛНЫ И ЖУРНАЛА СОБЫТИЙ
# ==========================================================

function TdLog(g: player, msg: text):
	set {-i} to 9
	loop 8 times:
		set {-prev} to {-i} - 1
		if {-td-log::%g%::%{-prev}%} is set:
			set {-td-log::%g%::%{-i}%} to {-td-log::%g%::%{-prev}%}
		remove 1 from {-i}
	set {-td-log::%g%::1} to msg
	loop {-td-online::%g%::*}:
		set {-tp} to %loop-value%
		if {-tp} is online and {-tp} has screen "Tower Defense" open:
			update screen "Tower Defense" for {-tp}:
				list from {-td-log::%g%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
					row "%loop-value%"

function TdSyncPos(g: player, id: text, x: number, y: number):
	set position of screen element "%id%" for {-td-online::%g%::*} to x y

function TdSyncAnim(g: player, id: text, x: number, y: number, dur: number):
	animate screen "%id%" for {-td-online::%g%::*} to x y in dur ticks

function TdSyncImg(g: player, id: text, tex: text):
	set image of screen element "%id%" for {-td-online::%g%::*} to tex

function TdSyncTxt(g: player, id: text, txt: text):
	set text of screen element "%id%" for {-td-online::%g%::*} to txt

function TdSyncShow(g: player, id: text):
	show screen element "%id%" to {-td-online::%g%::*}

function TdSyncHide(g: player, id: text):
	hide screen element "%id%" from {-td-online::%g%::*}

function TdSyncCell(g: player, col: integer, row: integer, cx: number, cy: number, tex: text, tip: text, hrad: number, hcol: text):
	loop {-td-online::%g%::*}:
		set {-tp} to %loop-value%
		if {-tp} is online and {-tp} has screen "Tower Defense" open:
			update screen "Tower Defense" for {-tp}:
				image "td:textures/gui/tile_build.png" at 0 0 size 22x22 texture 64x64 anchor center layer 3 id "c%col%_%row%" run TdCellClick(player, %col%, %row%) keep open tooltip "%tip%"
			set image of screen element "c%col%_%row%" for {-tp} to tex
			set position of screen element "c%col%_%row%" for {-tp} to cx cy
			if hrad > 0:
				set hover_circle of screen element "c%col%_%row%" for {-tp} to hrad color "%hcol%"
			else:
				set hover_circle of screen element "c%col%_%row%" for {-tp} to 0

function TdSyncStatus(g: player, txt: text):
	set text of screen element "status_txt" for {-td-online::%g%::*} to txt

function TdSyncSound(g: player, snd: text, vol: number, pit: number):
	play sound %snd% to {-td-online::%g%::*} with volume vol pitch pit

function TdSyncBar(g: player, id: text, val: number, mx: number):
	if mx > 0:
		set max of screen bar "%id%" for {-td-online::%g%::*} to mx
	set value of screen bar "%id%" for {-td-online::%g%::*} to val

function TdSyncBossBar(g: player, val: number, mx: number):
	TdSyncBar(g, "boss_bar", val, mx)

function TdSyncGoldScore(g: player):
	set text of screen element "hud_score" for {-td-online::%g%::*} to "&a%{-td-score::%g%}%"
	loop {-td-online::%g%::*}:
		set {-tp} to %loop-value%
		set text of screen element "hud_gold" for {-tp} to "&6%{-td-gold::%{-tp}%}%"

# --- Вычисление Радара следующей волны (иконка + короткий тег в HUD + подсказка контр-пика) ---
function TdCalcNextWaveRadar(g: player):
	set {-nw} to {-td-wave::%g%} + 1
	set {-mw} to {-td-maxw::%g%}
	set {-end} to {-td-endless::%g%}
	if {-end} is not 1 and {-nw} > {-mw}:
		set {-r-ico} to "td:textures/gui/icon_trophy.png"
		set {-r-hud} to "&6&l🏆 ФИНАЛ!"
		set {-r-hint} to "&6Финальная волна позади!"
		stop
	set {-rem5} to {-nw} % 5
	if {-rem5} is 0:
		set {-bk} to round({-nw} / 5)
		set {-bk3} to {-bk} % 3
		set {-bk2} to {-bk} % 2
		if {-end} is not 1 and {-nw} is {-mw}:
			set {-r-ico} to "td:textures/gui/mob_megaboss.png"
			set {-r-hud} to "&4☠ В.%{-nw}%: Владыка!"
			set {-r-hint} to "&4☠ РАДАР В.%{-nw}%: Финальный Босс Владыка Края! Готовьте Аркан 5А и Рейлган!"
		else if {-bk3} is 0:
			set {-r-ico} to "td:textures/gui/mob_megaboss.png"
			set {-r-hud} to "&4☠ В.%{-nw}%: Владыка!"
			set {-r-hint} to "&4☠ РАДАР В.%{-nw}%: Мега-Босс Владыка Края! Нужен фокус Макс.HP [T]!"
		else if {-bk} >= 3 and {-bk2} is 1:
			set {-r-ico} to "td:textures/gui/mob_iceboss.png"
			set {-r-hud} to "&b☠ В.%{-nw}%: Имп.Стужи"
			set {-r-hint} to "&b☠ РАДАР В.%{-nw}%: Босс Император Стужи! Включите приоритет Макс.HP [T]!"
		else:
			set {-r-ico} to "td:textures/gui/mob_boss.png"
			set {-r-hud} to "&c☠ В.%{-nw}%: Архидемон"
			set {-r-hint} to "&c☠ РАДАР В.%{-nw}%: Босс Архидемон! Эффективны Аркан-Шпиль и Рейлган!"
		stop

	set {-m13} to {-nw} % 13
	set {-r-ico} to "td:textures/gui/mob_slime.png"
	set {-r-hud} to "&aВ.%{-nw}%: Слаймы"
	set {-r-hint} to "&a📡 След. волна %{-nw}%: Зелёные Слаймы (обычные) — отличный фарм для Банков"
	if {-m13} is 2:
		set {-r-ico} to "td:textures/gui/mob_goblin.png"
		set {-r-hud} to "&eВ.%{-nw}%: Гоблин &7[Быстр]"
		set {-r-hint} to "&e📡 След. волна %{-nw}%: Гоблины-налётчики (очень быстрые!) — нужен Крио-Обелиск"
	else if {-m13} is 3:
		set {-r-ico} to "td:textures/gui/mob_orc.png"
		set {-r-hud} to "&2В.%{-nw}%: Орки &7[HP+]"
		set {-r-hint} to "&2📡 След. волна %{-nw}%: Боевые Орки (повышенное HP) — хороши Мортира и Реактор"
	else if {-m13} is 4:
		set {-r-ico} to "td:textures/gui/mob_spider.png"
		set {-r-hud} to "&cВ.%{-nw}%: Пауки &7[Рой]"
		set {-r-hint} to "&c📡 След. волна %{-nw}%: Пещерные Пауки (быстрый рой!) — сплеш Мортиры и Тесла"
	else if {-m13} is 5:
		set {-r-ico} to "td:textures/gui/mob_knight.png"
		set {-r-hud} to "&7В.%{-nw}%: Рыцари &7[Броня]"
		set {-r-hint} to "&7📡 След. волна %{-nw}%: Тёмные Рыцари (+38% HP) — пробивайте Магами и Ядом"
	else if {-m13} is 6:
		set {-r-ico} to "td:textures/gui/mob_ghost.png"
		set {-r-hud} to "&bВ.%{-nw}%: Призрак &7[Быстр]"
		set {-r-hint} to "&b📡 След. волна %{-nw}%: Призраки (быстрые) — ставьте цель «Быстрый» [T]!"
	else if {-m13} is 7:
		set {-r-ico} to "td:textures/gui/mob_necromancer.png"
		set {-r-hud} to "&5В.%{-nw}%: Некро &d[Реген]"
		set {-r-hint} to "&5📡 След. волна %{-nw}%: Некроманты (реген 3.5%/тик!) — Тесла 5Б отключает реген!"
	else if {-m13} is 8:
		set {-r-ico} to "td:textures/gui/mob_blaze.png"
		set {-r-hud} to "&6В.%{-nw}%: Ифрит &6[АнтиСлоу]"
		set {-r-hint} to "&6📡 След. волна %{-nw}%: Ифриты (иммунитет к замедлению!) — нужен чистый взрывной урон"
	else if {-m13} is 9:
		set {-r-ico} to "td:textures/gui/mob_assassin.png"
		set {-r-hud} to "&dВ.%{-nw}%: Ассасин &d[Уклон]"
		set {-r-hint} to "&d📡 След. волна %{-nw}%: Теневые Ассасины (25% уворот от стрел!) — Маги, Тесла или Маяк 5Б!"
	else if {-m13} is 10:
		set {-r-ico} to "td:textures/gui/mob_golem.png"
		set {-r-hud} to "&fВ.%{-nw}%: Голем &7[Танк]"
		set {-r-hint} to "&f📡 След. волна %{-nw}%: Железные Големы (+72% HP!) — Рейлган и Крио 5Б (+30% урона)"
	else if {-m13} is 11:
		set {-r-ico} to "td:textures/gui/mob_paladin.png"
		set {-r-hud} to "&bВ.%{-nw}%: Храмовник &b[Щит]"
		set {-r-hint} to "&b📡 След. волна %{-nw}%: Храмовники Эгиды (щит -35% урона!) — Тесла 5Б и Баллиста 5Б!"
	else if {-m13} is 12:
		set {-r-ico} to "td:textures/gui/mob_ravager.png"
		set {-r-hud} to "&4В.%{-nw}%: Разорит. &c[-2HP]"
		set {-r-hint} to "&4📡 След. волна %{-nw}%: Разорители (+85% HP, бьют базу на -2 HP!) — максимум контроля!"
	else if {-m13} is 0:
		set {-r-ico} to "td:textures/gui/mob_voidwalker.png"
		set {-r-hud} to "&5В.%{-nw}%: Вестник &d[Элита]"
		set {-r-hint} to "&5📡 След. волна %{-nw}%: Вестники Бездны (реген + 15% уворот) — опасная элита!"

function TdSyncHud(g: player):
	set {-sp} to "x1"
	if {-td-speed::%g%} is 2:
		set {-sp} to "&b&lx2"
	set {-m} to {-td-map::%g%}
	set {-mtag} to "&aДолина"
	if {-m} is 2:
		set {-mtag} to "&6Каньон"
	else if {-m} is 3:
		set {-mtag} to "&bЦитадель"
	else if {-m} is 4:
		set {-mtag} to "&2Болото"
	else if {-m} is 5:
		set {-mtag} to "&dРазлом"
	else if {-m} is 6:
		set {-mtag} to "&3Нексус"
	set {-pcnt} to size of {-td-team::%g%::*}
	set {-tstr} to "%{-mtag}% &7[%{-sp}%&7]"
	if {-pcnt} > 1:
		set {-tstr} to "%{-mtag}% &d%{-pcnt}%игр &7[%{-sp}%&7]"
	if {-td-endless::%g%} is 1:
		set text of screen element "hud_wave" for {-td-online::%g%::*} to "&d%{-td-wave::%g%}%/∞"
	else:
		set text of screen element "hud_wave" for {-td-online::%g%::*} to "&f%{-td-wave::%g%}%/%{-td-maxw::%g%}%"
	set text of screen element "hud_hp" for {-td-online::%g%::*} to "&c%{-td-hp::%g%}%"
	set text of screen element "hud_score" for {-td-online::%g%::*} to "&a%{-td-score::%g%}%"
	set text of screen element "hud_team" for {-td-online::%g%::*} to {-tstr}
	TdCalcNextWaveRadar(g)
	TdSyncImg(g, "hud_nico", {-r-ico})
	TdSyncTxt(g, "hud_ntxt", {-r-hud})
	loop {-td-online::%g%::*}:
		set {-tp} to %loop-value%
		set text of screen element "hud_gold" for {-tp} to "&6%{-td-gold::%{-tp}%}%"

function TdShowRange(p: player, tx: number, ty: number, rng: number, isBuff: number):
	hide screen element "rng_s" from p
	hide screen element "rng_m" from p
	hide screen element "rng_l" from p
	hide screen element "rng_b" from p
	if rng <= 0:
		stop
	if isBuff is 1:
		set position of screen element "rng_b" for p to tx ty
		show screen element "rng_b" to p
		stop
	if rng >= 140:
		set position of screen element "rng_l" for p to tx ty
		show screen element "rng_l" to p
	else if rng >= 95:
		set position of screen element "rng_m" for p to tx ty
		show screen element "rng_m" to p
	else:
		set position of screen element "rng_s" for p to tx ty
		show screen element "rng_s" to p

# --- Пересчёт баффов Боевых Маяков (#9: Путь А Знамя Империи / Путь Б Радар Наведения) ---

function TdRecalcBuffs(g: player):
	set {-tmax} to {-td-tmax::%g%}
	if {-tmax} <= 0:
		stop
	loop {-tmax} times:
		set {-i} to %loop-number%
		if {-td-ta::%g%::%{-i}%} is 1:
			set {-td-tbuff::%g%::%{-i}%} to 1.0
			set {-td-trngb::%g%::%{-i}%} to 1.0
			set {-td-tfast::%g%::%{-i}%} to 0
			set {-td-ttrue::%g%::%{-i}%} to 0
	loop {-tmax} times:
		set {-bi} to %loop-number%
		if {-td-ta::%g%::%{-bi}%} is 1 and {-td-tt::%g%::%{-bi}%} is 9:
			set {-bl} to {-td-tl::%g%::%{-bi}%}
			set {-bevo} to {-td-tevo::%g%::%{-bi}%}
			set {-bx} to {-td-tx::%g%::%{-bi}%}
			set {-by} to {-td-ty::%g%::%{-bi}%}
			TdTowerRange(g, 9, {-bl}, {-bevo}, 1.0)
			set {-br2} to {-td-tmp-rng} * {-td-tmp-rng}
			set {-bmul} to 1.18 + ({-bl} - 1) * 0.08
			set {-rmul} to 1.0
			if {-bl} >= 5:
				if {-bevo} is 2:
					set {-bmul} to 1.38
					set {-rmul} to 1.22
				else:
					set {-bmul} to 1.55
			loop {-tmax} times:
				set {-ti} to %loop-number%
				if {-td-ta::%g%::%{-ti}%} is 1 and {-td-tt::%g%::%{-ti}%} is not 9 and {-td-tt::%g%::%{-ti}%} is not 8:
					set {-dx} to {-td-tx::%g%::%{-ti}%} - {-bx}
					set {-dy} to {-td-ty::%g%::%{-ti}%} - {-by}
					if {-dx} * {-dx} + {-dy} * {-dy} <= {-br2}:
						if {-bmul} > {-td-tbuff::%g%::%{-ti}%}:
							set {-td-tbuff::%g%::%{-ti}%} to {-bmul}
						if {-rmul} > {-td-trngb::%g%::%{-ti}%}:
							set {-td-trngb::%g%::%{-ti}%} to {-rmul}
						if {-bl} >= 5:
							if {-bevo} is 2:
								set {-td-ttrue::%g%::%{-ti}%} to 1
							else:
								set {-td-tfast::%g%::%{-ti}%} to 1
	loop {-tmax} times:
		set {-ti} to %loop-number%
		if {-td-ta::%g%::%{-ti}%} is 1:
			TdSyncTowerVisual(g, {-ti})

function TdGetPrioName(prio: number):
	set {-td-tmp-pname} to "&aПервый"
	if prio is 2:
		set {-td-tmp-pname} to "&cМакс.HP"
	else if prio is 3:
		set {-td-tmp-pname} to "&eСлабый"
	else if prio is 4:
		set {-td-tmp-pname} to "&bБыстрый"

function TdLoadEvoMeta(tt: number):
	if tt is 1:
		set {-ea-name} to "Шквал 5А"
		set {-ea-desc} to "&fСтреляет сразу%nl%&fпо &e2 разным целям"
		set {-ea-short} to "Шквал (2 цели)"
		set {-eb-name} to "Пронзатель 5Б"
		set {-eb-desc} to "&f+65%% урон, пробивает%nl%&bщит/уворот &f+ быстрым"
		set {-eb-short} to "Пронзатель (анти-щит/уклон)"
	else if tt is 2:
		set {-ea-name} to "Напалм 5А"
		set {-ea-desc} to "&fОгромный взрыв +%nl%&6длительный ожог"
		set {-ea-short} to "Напалм (сплеш + ожог)"
		set {-eb-name} to "Кластер 5Б"
		set {-eb-desc} to "&fx1.45 урон взрыва +%nl%&bконтузия (стан 2т)"
		set {-eb-short} to "Кластер (x1.45 + стан)"
	else if tt is 3:
		set {-ea-name} to "Стужа 5А"
		set {-ea-desc} to "&f55%% замедление +%nl%&b18%% заморозка мобов"
		set {-ea-short} to "Стужа (55%% слоу + фриз)"
		set {-eb-name} to "Хрупкий Лёд 5Б"
		set {-eb-desc} to "&fВсе башни бьют по%nl%&bзамёрзшим на +30%%!"
		set {-eb-short} to "Хрупкий Лёд (+30%% урон)"
	else if tt is 4:
		set {-ea-name} to "Аннигилятор 5А"
		set {-ea-desc} to "&fx2.2 Боссам +%nl%&d5%% от макс.HP цели"
		set {-ea-short} to "Аннигилятор (x2.2 Боссам)"
		set {-eb-name} to "Сингулярность 5Б"
		set {-eb-desc} to "&fМаг-взрыв вокруг +%nl%&bотброс моба назад!"
		set {-eb-short} to "Сингулярность (сплеш+отброс)"
	else if tt is 5:
		set {-ea-name} to "Цепной Шторм 5А"
		set {-ea-desc} to "&fЦепь на &e6 целей&f +%nl%&690%% урон и микро-стан"
		set {-ea-short} to "Шторм (6 целей + стан)"
		set {-eb-name} to "Сверхпроводник 5Б"
		set {-eb-desc} to "&fx1.8 урон (2 цели) +%nl%&bсжигает щит и реген!"
		set {-eb-short} to "Сверхпроводник (ломает щит)"
	else if tt is 6:
		set {-ea-name} to "Палач 5А"
		set {-ea-desc} to "&fКрит 45%% (x2.5) +%nl%&cКазнь врагов <22%% HP"
		set {-ea-short} to "Палач (крит + Казнь <22%%)"
		set {-eb-name} to "Гаусс-Калибр 5Б"
		set {-eb-desc} to "&f+35 дальн., x2.05 урон%nl%&b100%% пробитие брони"
		set {-eb-short} to "Гаусс (+35 дальн., пробитие)"
	else if tt is 7:
		set {-ea-name} to "Пандемия 5А"
		set {-ea-desc} to "&fЗаразное облако яда%nl%&aна всех врагов рядом"
		set {-ea-short} to "Пандемия (чума по области)"
		set {-eb-name} to "Био-Взрыв 5Б"
		set {-eb-desc} to "&fx1.5 кислота + &bвзрыв%nl%&bтуши &fпри смерти моба!"
		set {-eb-short} to "Био-Взрыв (взрыв трупа)"
	else if tt is 8:
		set {-ea-name} to "Золотой Дворец 5А"
		set {-ea-desc} to "&6+185з &fза волну +%nl%&c+1 HP &fвашей базе!"
		set {-ea-short} to "Дворец (+185з и +1 HP)"
		set {-eb-name} to "Центробанк 5Б"
		set {-eb-desc} to "&6+130з &f+ &b12%% вклада%nl%&7(до +290з за волну!)"
		set {-eb-short} to "Центробанк (+130з + 12%% вклад)"
	else:
		set {-ea-name} to "Знамя Империи 5А"
		set {-ea-desc} to "&d+55%% урон&f, ускорение%nl%&fстрельбы и &6+25з/волну"
		set {-ea-short} to "Знамя (+55%% урон, скор.)"
		set {-eb-name} to "Радар Наведения 5Б"
		set {-eb-desc} to "&b+38%% урон, +22%% дальн.%nl%&fи меткость по увороту!"
		set {-eb-short} to "Радар (+38%% урон, +22%% дальн.)"

function TdSyncTowerVisual(g: player, tid: number):
	set {-tc} to {-td-tcol::%g%::%tid%}
	set {-tr} to {-td-trow::%g%::%tid%}
	set {-tt} to {-td-tt::%g%::%tid%}
	set {-tl} to {-td-tl::%g%::%tid%}
	set {-tevo} to {-td-tevo::%g%::%tid%}
	set {-tprio} to {-td-tprio::%g%::%tid%}
	if {-tprio} is not set or {-tprio} <= 0:
		set {-tprio} to 1
	set {-tx} to {-td-tx::%g%::%tid%}
	set {-ty} to {-td-ty::%g%::%tid%}
	set {-own} to {-td-towner::%g%::%tid%}
	set {-ref} to round({-td-tcost::%g%::%tid%} * 0.7)
	set {-bmul} to {-td-tbuff::%g%::%tid%}
	if {-bmul} is not set:
		set {-bmul} to 1.0
	set {-rmul} to {-td-trngb::%g%::%tid%}
	if {-rmul} is not set:
		set {-rmul} to 1.0

	TdLoadEvoMeta({-tt})
	set {-tex} to "td:textures/gui/tower_archer.png"
	set {-tname} to "&eБаллиста"
	set {-bdmg} to 15
	if {-tt} is 2:
		set {-tex} to "td:textures/gui/tower_cannon.png"
		set {-tname} to "&6Мортира"
		set {-bdmg} to 36
	else if {-tt} is 3:
		set {-tex} to "td:textures/gui/tower_frost.png"
		set {-tname} to "&bКрио-Обелиск"
		set {-bdmg} to 8
	else if {-tt} is 4:
		set {-tex} to "td:textures/gui/tower_mage.png"
		set {-tname} to "&dАркан-Шпиль"
		set {-bdmg} to 32
	else if {-tt} is 5:
		set {-tex} to "td:textures/gui/tower_tesla.png"
		set {-tname} to "&bПлазмо-Тесла"
		set {-bdmg} to 20
	else if {-tt} is 6:
		set {-tex} to "td:textures/gui/tower_sniper.png"
		set {-tname} to "&cРейлган"
		set {-bdmg} to 56
	else if {-tt} is 7:
		set {-tex} to "td:textures/gui/tower_poison.png"
		set {-tname} to "&aЧумной Реактор"
		set {-bdmg} to 12
	else if {-tt} is 8:
		set {-tex} to "td:textures/gui/tower_farm.png"
		set {-tname} to "&6Монетный Двор"
		set {-bdmg} to 0
	else if {-tt} is 9:
		set {-tex} to "td:textures/gui/tower_buffer.png"
		set {-tname} to "&dБоевой Маяк"
		set {-bdmg} to 0

	set {-st} to "&e★"
	if {-tl} is 2:
		set {-st} to "&6★★"
	else if {-tl} is 3:
		set {-st} to "&d★★★"
	else if {-tl} is 4:
		set {-st} to "&b★★★★"
	else if {-tl} >= 5:
		if {-tevo} is 2:
			set {-st} to "&b&l✦5Б"
		else:
			set {-st} to "&6&l✦5А"

	TdTowerRange(g, {-tt}, {-tl}, {-tevo}, {-rmul})
	set {-rng} to {-td-tmp-rng}

	set {-mapMul} to 1.0
	if {-td-map::%g%} is 2:
		set {-mapMul} to 1.1
	else if {-td-map::%g%} is 6:
		set {-mapMul} to 1.12

	set {-pstr} to ""
	if {-tt} < 8 and {-tt} is not 3:
		TdGetPrioName({-tprio})
		set {-pstr} to "%nl%&8▪ &7Цель [T]: %{-td-tmp-pname}%"

	if {-tt} is 8:
		set {-inc} to 28
		if {-tl} is 2:
			set {-inc} to 50
		else if {-tl} is 3:
			set {-inc} to 80
		else if {-tl} is 4:
			set {-inc} to 120
		else if {-tl} >= 5:
			if {-tevo} is 2:
				set {-inc} to 130
			else:
				set {-inc} to 185
		set {-stat} to "&8▪ &7Доход: &6+%{-inc}%з/волну"
		if {-tl} >= 5 and {-tevo} is 2:
			set {-stat} to "&8▪ &7Доход: &6+130з &b+ 12%% вклада"
	else if {-tt} is 9:
		set {-bpct} to 18 + ({-tl} - 1) * 8
		if {-tl} >= 5:
			if {-tevo} is 2:
				set {-bpct} to 38
			else:
				set {-bpct} to 55
		set {-stat} to "&8▪ &7Бафф-аура: &d+%{-bpct}%% урона &8| &7Радиус: &b%{-rng}%"
	else:
		set {-cdmg} to round({-bdmg} * (1 + ({-tl} - 1) * 0.55) * {-bmul} * {-mapMul})
		if {-tl} >= 5:
			if {-tt} is 1 and {-tevo} is 2:
				set {-cdmg} to round({-cdmg} * 1.65)
			else if {-tt} is 6 and {-tevo} is 2:
				set {-cdmg} to round({-cdmg} * 2.05)
			else:
				set {-cdmg} to round({-cdmg} * 1.4)
		set {-bstr} to ""
		if {-bmul} > 1.01:
			set {-bp} to round(({-bmul} - 1.0) * 100)
			set {-bstr} to " &d(+%{-bp}%% Маяк)"
		if {-tt} is 3:
			set {-stat} to "&8▪ &7Аура: &b%{-cdmg}% &8| &7Радиус: &b%{-rng}%%{-bstr}%"
		else:
			set {-stat} to "&8▪ &7Урон: &f%{-cdmg}% &8| &7Дальн: &b%{-rng}%%{-bstr}%%{-pstr}%"

	if {-tl} >= 5:
		set {-evod} to {-ea-short}
		if {-tevo} is 2:
			set {-evod} to {-eb-short}
		if {-tt} < 8 and {-tt} is not 3:
			set {-act} to "&6✦ %{-evod}% &8| &bЛКМ: Сменить цель &8| &cX: +%{-ref}%з"
		else:
			set {-act} to "&6✦ %{-evod}% &8| &cX: +%{-ref}%з"
	else if {-tl} is 4:
		set {-act} to "&6▶ ЛКМ: Выбор ветки ✦5А / ✦5Б (570з) &8| &cX: +%{-ref}%з"
	else:
		set {-up} to 95
		if {-tl} is 2:
			set {-up} to 210
		else if {-tl} is 3:
			set {-up} to 360
		set {-nl} to {-tl} + 1
		set {-act} to "&a▶ ЛКМ: Ур.%{-nl}% &6(%{-up}%з) &8| &cX: +%{-ref}%з"

	set {-tip} to "&b&l▍ %{-tname}% %{-st}% &8[Ур.%{-tl}%]%nl%%{-stat}%%nl%&8▪ &7Владелец: &f%{-own}%%nl%%{-act}%"
	set {-hc} to "#38BDF8"
	if {-tt} is 9:
		set {-hc} to "#FACC15"
	else if {-tl} >= 5 and {-tevo} is 2:
		set {-hc} to "#06B6D4"
	TdSyncCell(g, {-tc}, {-tr}, {-tx}, {-ty}, {-tex}, {-tip}, {-rng}, {-hc})
	set {-sy} to {-ty} + 8
	TdSyncPos(g, "st%tid%", {-tx}, {-sy})
	TdSyncTxt(g, "st%tid%", {-st})
	TdSyncShow(g, "st%tid%")

# ==========================================================
#  ГЛАВНОЕ МЕНЮ: 6 HD КАРТ, БЕСКОНЕЧНЫЙ РЕЖИМ, ТОП И БАЗА ЗНАНИЙ
# ==========================================================

function TdOpenMenu(p: player):
	TdOnLeave(p)
	if {-td-map::%p%} is not set:
		set {-td-map::%p%} to 1
	if {-td-diff::%p%} is not set:
		set {-td-diff::%p%} to 2
	if {-td-team::%p%::*} is empty:
		add %p% to {-td-team::%p%::*}
	open screen "Tower Defense" to p:
		box at 0 0 size 460x262 anchor center color #EE090E1A gradient #EE111C33 border #FF38BDF8 border_width 1 radius 10 shadow blur layer 0
		box at 0 -115 size 450x24 anchor center color #FF1D4ED8 to #FF7C3AED horizontal radius 6 layer 1
		text "&b&l✦ &f&lЗАЩИТА БАШНЯМИ &b&lULTRA HD v6 &b&l✦" at 0 -115 anchor center shadow layer 2
		text "&76 карт (Телепорты!) | 18 эволюций 5★ + Приоритеты целей | Бесконечный режим ∞" at 0 -94 anchor center shadow scale 0.92 layer 2

		# 6 карточек под HD превью карт + плавный индикатор выбора
		box at -180 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at -108 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at -36 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at 36 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at 108 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at 180 -44 size 68x52 anchor center color #CC162032 border #6606B6D4 radius 5 shadow layer 1
		box at -180 -15 size 62x2 anchor center color #FF22C55E radius 1 id map_sel layer 3

		image "td:textures/gui/map_valley.png" at -180 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 1) keep open tooltip "&a&l1. Изумрудная долина%nl%&8▪ &7Маршрут: Классический S-путь%nl%&8▪ &7Все клетки свободны%nl%&a✦ Бонус: &f+20 стартового золота"
		text "&a1.Долина" at -180 -5 anchor center shadow scale 0.85 layer 2 id m_lbl1

		image "td:textures/gui/map_volcano.png" at -108 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 2) keep open tooltip "&6&l2. Лавовый каньон%nl%&8▪ &7Маршрут: Двойной зигзаг%nl%&6✦ Особенность: &f+10% урон башен%nl%&c⚠ Угроза: &fвраги на 8% быстрее"
		text "&72.Каньон" at -108 -5 anchor center shadow scale 0.85 layer 2 id m_lbl2

		image "td:textures/gui/map_ice.png" at -36 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 3) keep open tooltip "&b&l3. Ледяная цитадель%nl%&8▪ &7Маршрут: Арктический серпантин%nl%&b✦ Особенность: &f+12% дальность всех башен"
		text "&73.Цитадель" at -36 -5 anchor center shadow scale 0.85 layer 2 id m_lbl3

		image "td:textures/gui/map_swamp.png" at 36 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 4) keep open tooltip "&2&l4. Проклятое болото%nl%&c⚠ 18 клеток трясины (нельзя строить!)%nl%&6✦ Бонус: &f+20% золота за убийство мобов%nl%&c⚠ Угроза: &f+15% HP у всех врагов"
		text "&74.Болото" at 36 -5 anchor center shadow scale 0.85 layer 2 id m_lbl4

		image "td:textures/gui/map_void.png" at 108 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 5) keep open tooltip "&d&l5. Небесный разлом &c[ХАРДКОР!]%nl%&c⚠ Короткий штурмовой путь + 30 обрывов!%nl%&c⚠ Враги: +20% HP и +15% скорость%nl%&d✦ Награда: &fx1.5 очков рекорда"
		text "&75.Разлом" at 108 -5 anchor center shadow scale 0.85 layer 2 id m_lbl5

		image "td:textures/gui/map_nexus.png" at 180 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 6) keep open tooltip "&3&l6. Хроно-Нексус &b[ТЕЛЕПОРТЫ!]%nl%&b🌀 Маршрут: 3 острова + 2 пары порталов (А и Б)%nl%&8▪ &7База в центре! Варп снимает слоу и лечит 5% HP%nl%&b✦ Бонус: &f+12% урон, +8% дальность, x1.4 очк.%nl%&c⚠ Угроза: &f+12% HP врагов + 19 разломов"
		text "&b6.Нексус" at 180 -5 anchor center shadow scale 0.85 layer 2 id m_lbl6

		# Блок режима кампании / Бесконечного режима (4 кнопки)
		box at 0 52 size 436x72 anchor center color #AA111827 border #2238BDF8 radius 6 layer 1
		text "&b&lРЕЖИМ И СЛОЖНОСТЬ КАМПАНИИ" at 0 24 anchor center shadow layer 2
		button "&aЛёгкий (10в)" at -154 43 size 96x20 anchor center layer 2 run TdPickDiff(player, 1) keep open tooltip "&aЛёгкий режим%nl%&8▪ &710 волн | 2 босса | 15 HP | 140з"
		button "&eСредний (20в)" at -51 43 size 98x20 anchor center layer 2 run TdPickDiff(player, 2) keep open tooltip "&eСредний режим%nl%&8▪ &720 волн | 4 босса | 10 HP | 120з"
		button "&cТяжёлый (30в)" at 52 43 size 98x20 anchor center layer 2 run TdPickDiff(player, 3) keep open tooltip "&cТяжёлый режим%nl%&8▪ &730 волн | 6 боссов | 8 HP | 110з"
		button "&d&l∞ Бесконечный" at 156 43 size 100x20 anchor center layer 2 run TdPickDiff(player, 4) keep open tooltip "&d&l∞ Бесконечное выживание!%nl%&8▪ &7Волны идут без конца (1..∞)%nl%&8▪ &7Босс каждые 5 волн + скейлинг угрозы%nl%&8▪ &7Старт: 10 HP | 125з | x1.25 очков!"

		text "&7Выбрано: &aДолина &7| &eСредний" at 0 68 anchor center shadow scale 0.92 layer 2 id menu_info
		text "&dКоманда (1/4): &f%p% &8| &7Кооп: &e/td coop <ник>" at 0 80 anchor center shadow scale 0.88 layer 2 id menu_team
		button "&a&l▶ ИГРАТЬ" at -136 107 size 132x22 anchor center layer 2 run TdStartGame(player) keep open hover_sound block.amethyst_block.chime hover_volume 0.45 hover_pitch 1.25
		button "&6&l🏆 ТОП ИГРОКОВ" at 6 107 size 126x22 anchor center layer 2 run TdOpenTopGui(player) keep open hover_sound ui.button.click hover_volume 0.35 hover_pitch 1.3 tooltip "&6Открыть Зал Славы с 3D-подиумом лидеров!"
		button "&b&l📖 БАЗА ЗНАНИЙ" at 142 107 size 126x22 anchor center layer 2 run TdOpenWikiGui(player, 1, 1) keep open hover_sound ui.button.click hover_volume 0.35 hover_pitch 1.35 tooltip "&bЭнциклопедия всех 9 башен (ветки 5А/5Б)%nl%&bи бестиарий всех 16 врагов и боссов!"
	TdRefreshMenuInfo(p)

function TdPickMap(p: player, m: number):
	set {-td-map::%p%} to m
	play sound ui.button.click to p with volume 0.45 pitch 1.3
	TdRefreshMenuInfo(p)

function TdPickDiff(p: player, d: number):
	set {-td-diff::%p%} to d
	play sound ui.button.click to p with volume 0.45 pitch 1.2
	TdRefreshMenuInfo(p)

function TdRefreshMenuInfo(p: player):
	set {-m} to {-td-map::%p%}
	set {-d} to {-td-diff::%p%}
	set text of screen element "m_lbl1" for p to "&71.Долина"
	set text of screen element "m_lbl2" for p to "&72.Каньон"
	set text of screen element "m_lbl3" for p to "&73.Цитадель"
	set text of screen element "m_lbl4" for p to "&74.Болото"
	set text of screen element "m_lbl5" for p to "&75.Разлом"
	set text of screen element "m_lbl6" for p to "&76.Нексус"
	set {-mn} to "&aДолина (+20з)"
	if {-m} is 1:
		set text of screen element "m_lbl1" for p to "&a&l▶ 1.Долина"
		animate screen "map_sel" for p to -180 -15 in 4 ticks
	else if {-m} is 2:
		set {-mn} to "&6Каньон (+10% урон, +8% скор.)"
		set text of screen element "m_lbl2" for p to "&6&l▶ 2.Каньон"
		animate screen "map_sel" for p to -108 -15 in 4 ticks
	else if {-m} is 3:
		set {-mn} to "&bЦитадель (+12% дальность)"
		set text of screen element "m_lbl3" for p to "&b&l▶ 3.Цитадель"
		animate screen "map_sel" for p to -36 -15 in 4 ticks
	else if {-m} is 4:
		set {-mn} to "&2Болото (+20% золота, +15% HP)"
		set text of screen element "m_lbl4" for p to "&2&l▶ 4.Болото"
		animate screen "map_sel" for p to 36 -15 in 4 ticks
	else if {-m} is 5:
		set {-mn} to "&dРазлом (ХАРДКОР, x1.5 очк.)"
		set text of screen element "m_lbl5" for p to "&d&l▶ 5.Разлом"
		animate screen "map_sel" for p to 108 -15 in 4 ticks
	else:
		set {-mn} to "&3Хроно-Нексус (ТЕЛЕПОРТЫ, x1.4 очк.)"
		set text of screen element "m_lbl6" for p to "&b&l▶ 6.Нексус"
		animate screen "map_sel" for p to 180 -15 in 4 ticks
	set {-dn} to "&eСредний (20 волн)"
	if {-d} is 1:
		set {-dn} to "&aЛёгкий (10 волн)"
	else if {-d} is 3:
		set {-dn} to "&cТяжёлый (30 волн)"
	else if {-d} is 4:
		set {-dn} to "&d&l∞ Бесконечный режим"
	set text of screen element "menu_info" for p to "&7Карта: %{-mn}% &8| %{-dn}%"
	set {-pcnt} to size of {-td-team::%p%::*}
	set {-names} to join {-td-team::%p%::*} with ", "
	set text of screen element "menu_team" for p to "&dКоманда (%{-pcnt}%/4): &f%{-names}% &8| &7Кооп: &e/td coop <ник>"

# ==========================================================
#  GUI ЗАЛ СЛАВЫ: 3D-ПОДИУМ ТОП-3 И ТАБЛИЦА ЛИДЕРОВ ТОП-12
# ==========================================================

function TdOpenTopGui(p: player):
	TdOnLeave(p)
	loop 12 times:
		set {-k} to %loop-number%
		set {-lbt::%{-k}%} to "&8— Свободное место —"
		set {-lbr::%{-k}%} to "&80 очк."
		set {-lbh::%{-k}%} to "MHF_Question"
		set {-lbm::%{-k}%} to "&7Сыграйте матч в /td, чтобы занять место!"

	set {-p1-skin} to "MHF_Question"
	set {-p2-skin} to "MHF_Question"
	set {-p3-skin} to "MHF_Question"
	set {-p1-lbl} to "&7Пусто"
	set {-p2-lbl} to "&7Пусто"
	set {-p3-lbl} to "&7Пусто"
	set {-p1-sc} to "&8—"
	set {-p2-sc} to "&8—"
	set {-p3-sc} to "&8—"

	set {-my-rank} to 0
	set {-my-sc} to 0
	if {td::lb::%p%} is set:
		set {-my-sc} to {td::lb::%p%}
	set {-my-meta} to "&7Нет сыгранных матчей"
	if {td::lb_meta::%p%} is set:
		set {-my-meta} to {td::lb_meta::%p%}

	set {-idx} to 0
	if {td::lb::*} is not empty:
		loop {td::lb::*} sorted descending:
			add 1 to {-idx}
			set {-who} to "%loop-index%"
			set {-val} to loop-value
			if {-who} is "%p%":
				set {-my-rank} to {-idx}
			if {-idx} <= 12:
				set {-meta} to "&7Кампания TD"
				if {td::lb_meta::%{-who}%} is set:
					set {-meta} to {td::lb_meta::%{-who}%}
				set {-lbt::%{-idx}%} to "&f%{-who}% &8• %{-meta}%"
				set {-lbr::%{-idx}%} to "&a%{-val}% очк."
				set {-lbh::%{-idx}%} to {-who}
				set {-lbm::%{-idx}%} to "&e#%{-idx}% &f%{-who}%%nl%&8▪ &7Рекорд: &a%{-val}% очков%nl%&8▪ &7Детали: %{-meta}%"
				if {-idx} is 1:
					set {-p1-skin} to {-who}
					set {-p1-lbl} to "&6&l👑 %{-who}%"
					set {-p1-sc} to "&e%{-val}% очк."
				else if {-idx} is 2:
					set {-p2-skin} to {-who}
					set {-p2-lbl} to "&f🥈 %{-who}%"
					set {-p2-sc} to "&b%{-val}% очк."
				else if {-idx} is 3:
					set {-p3-skin} to {-who}
					set {-p3-lbl} to "&6🥉 %{-who}%"
					set {-p3-sc} to "&6%{-val}% очк."

	set {-my-line} to "&7Ваш рекорд: &8пока нет записей"
	if {-my-rank} > 0:
		set {-my-line} to "&7Вы: &e#%{-my-rank}% &8| &a%{-my-sc}% очк. &8(%{-my-meta}%&8)"

	open screen "Tower Defense" to p:
		box at 0 0 size 460x262 anchor center color #F0080D1A gradient #F0111C34 border #FFFACC15 border_width 1 radius 10 shadow blur layer 0
		box at 0 -115 size 448x22 anchor center color #FFB45309 to #FF7C3AED horizontal radius 6 layer 1
		text "&6&l🏆 ЗАЛ СЛАВЫ TOWER DEFENSE — ЛУЧШИЕ СТРАТЕГИ 🏆" at 0 -115 anchor center shadow layer 2
		button "◀ В меню" at -192 -115 size 62x16 anchor center layer 3 run TdOpenMenu(player) keep open
		button "📖 База знаний" at 178 -115 size 88x16 anchor center layer 3 run TdOpenWikiGui(player, 1, 1) keep open

		# Левая панель: 3D-подиум Топ-3 Чемпионов + карточка игрока
		box at -118 8 size 206x212 anchor center color #CC0D1526 border #44FACC15 radius 7 layer 1
		text "&e&l✦ ПОДИУМ ЧЕМПИОНОВ ✦" at -118 -87 anchor center shadow scale 0.9 layer 2

		# Постаменты #2 (слева), #1 (центр, выше!), #3 (справа)
		box at -176 34 size 56x28 anchor center color #CC334155 border #AACBD5E1 radius 4 layer 2
		box at -118 26 size 62x44 anchor center color #CC78350F gradient #CCB45309 border #FFFACC15 radius 4 layer 2
		box at -60 38 size 56x20 anchor center color #CC431407 border #AAD97706 radius 4 layer 2

		player "%{-p2-skin}%" at -176 -16 size 46x72 anchor center scale 28 look cursor walk hover_scale 1.06 layer 4 tooltip "&f🥈 2-е место: %{-p2-lbl}%%nl%&7Счёт: %{-p2-sc}%"
		player "%{-p1-skin}%" at -118 -30 size 54x84 anchor center scale 33 look cursor walk helmet golden_helmet weapon diamond_sword hover_scale 1.08 layer 5 tooltip "&6👑 Чемпион #1: %{-p1-lbl}%%nl%&7Счёт: %{-p1-sc}%"
		player "%{-p3-skin}%" at -60 -10 size 44x68 anchor center scale 26 look cursor walk hover_scale 1.06 layer 4 tooltip "&6🥉 3-е место: %{-p3-lbl}%%nl%&7Счёт: %{-p3-sc}%"

		text "%{-p2-lbl}%" at -176 26 anchor center shadow scale 0.68 layer 6
		text "%{-p2-sc}%" at -176 38 anchor center shadow scale 0.65 layer 6
		text "%{-p1-lbl}%" at -118 14 anchor center shadow scale 0.75 layer 6
		text "%{-p1-sc}%" at -118 28 anchor center shadow scale 0.72 layer 6
		text "&6&l#1" at -118 40 anchor center shadow scale 0.8 layer 6
		text "%{-p3-lbl}%" at -60 33 anchor center shadow scale 0.68 layer 6
		text "%{-p3-sc}%" at -60 43 anchor center shadow scale 0.62 layer 6

		# Личная карточка игрока внизу слева
		box at -118 82 size 194x46 anchor center color #DD090F1D border #4438BDF8 radius 5 layer 2
		player "%p%" at -194 82 size 26x38 anchor center scale 17 look cursor layer 4
		text "&b&lВАШ ЛИЧНЫЙ ПРОФИЛЬ" at -106 68 anchor center shadow scale 0.78 layer 3
		text "%{-my-line}%" at -106 82 anchor center shadow scale 0.72 layer 3
		text "&8Рекорды сохраняются в соло и коопе!" at -106 95 anchor center shadow scale 0.66 layer 3

		# Правая панель: Полный список Топ-12 со скинами голов и бейджами
		box at 107 8 size 230x212 anchor center color #CC0D1526 border #4438BDF8 radius 7 layer 1
		list vertical at 107 8 size 222x204 anchor center row_height 20 spacing 2 header "&e&l📋 РЕЙТИНГ ТОП-12 ИГРОКОВ" align left background #55070B14 border #2238BDF8 scrollbar layer 3 id lb_list:
			row "%{-lbt::1}%" head "%{-lbh::1}%" badge "#1" badge_color #FACC15 right "%{-lbr::1}%" tooltip "%{-lbm::1}%" hover_sound block.note_block.chime volume 0.35 pitch 1.5
			row "%{-lbt::2}%" head "%{-lbh::2}%" badge "#2" badge_color #CBD5E1 right "%{-lbr::2}%" tooltip "%{-lbm::2}%" hover_sound block.note_block.hat volume 0.3 pitch 1.35
			row "%{-lbt::3}%" head "%{-lbh::3}%" badge "#3" badge_color #D97706 right "%{-lbr::3}%" tooltip "%{-lbm::3}%" hover_sound block.note_block.hat volume 0.3 pitch 1.28
			separator "&8Претенденты"
			row "%{-lbt::4}%" head "%{-lbh::4}%" badge "#4" badge_color #0284C7 right "%{-lbr::4}%" tooltip "%{-lbm::4}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::5}%" head "%{-lbh::5}%" badge "#5" badge_color #0284C7 right "%{-lbr::5}%" tooltip "%{-lbm::5}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::6}%" head "%{-lbh::6}%" badge "#6" badge_color #0284C7 right "%{-lbr::6}%" tooltip "%{-lbm::6}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::7}%" head "%{-lbh::7}%" badge "#7" badge_color #0284C7 right "%{-lbr::7}%" tooltip "%{-lbm::7}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::8}%" head "%{-lbh::8}%" badge "#8" badge_color #0284C7 right "%{-lbr::8}%" tooltip "%{-lbm::8}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::9}%" head "%{-lbh::9}%" badge "#9" badge_color #0284C7 right "%{-lbr::9}%" tooltip "%{-lbm::9}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::10}%" head "%{-lbh::10}%" badge "#10" badge_color #334155 right "%{-lbr::10}%" tooltip "%{-lbm::10}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::11}%" head "%{-lbh::11}%" badge "#11" badge_color #334155 right "%{-lbr::11}%" tooltip "%{-lbm::11}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
			row "%{-lbt::12}%" head "%{-lbh::12}%" badge "#12" badge_color #334155 right "%{-lbr::12}%" tooltip "%{-lbm::12}%" hover_sound block.note_block.hat volume 0.25 pitch 1.2
	play sound block.beacon.activate to p with volume 0.35 pitch 1.5

# ==========================================================
#  GUI ЭНЦИКЛОПЕДИЯ: 9 БАШЕН (ВЕТКИ 5А/5Б) И 16 ВРАГОВ/БОССОВ
# ==========================================================

function TdOpenWikiGui(p: player, tab: number, idx: number):
	TdOnLeave(p)
	set {-td-wtab::%p%} to tab
	set {-td-widx::%p%} to idx
	if tab is 1:
		open screen "Tower Defense" to p:
			box at 0 0 size 460x262 anchor center color #F0080D1A gradient #F0101B32 border #FF38BDF8 border_width 1 radius 10 shadow blur layer 0
			box at 0 -115 size 448x22 anchor center color #FF0284C7 to #FF4F46E5 horizontal radius 6 layer 1
			text "&b&l📖 ЭНЦИКЛОПЕДИЯ TD — АРСЕНАЛ БАШЕН И ЭВОЛЮЦИИ" at 0 -115 anchor center shadow scale 0.92 layer 2
			button "◀ В меню" at -192 -115 size 62x16 anchor center layer 3 run TdOpenMenu(player) keep open
			button "🏆 Топ" at 196 -115 size 54x16 anchor center layer 3 run TdOpenTopGui(player) keep open

			# Переключатель вкладок (Башни / Бестиарий врагов)
			button "&b&l▸ 🏰 Башни и 5★ (9)" at -64 -91 size 124x16 anchor center layer 3 run TdOpenWikiGui(player, 1, 1) keep open
			button "&7👾 Бестиарий врагов (16)" at 68 -91 size 132x16 anchor center layer 3 run TdOpenWikiGui(player, 2, 1) keep open

			# Левая карточка подробного досье выбранной башни
			box at -110 17 size 222x194 anchor center color #CC0D1526 border #5538BDF8 radius 7 layer 1
			box at -188 -46 size 46x46 anchor center color #EE132038 border #AA38BDF8 radius 6 layer 2
			image "td:textures/gui/tower_archer.png" at -188 -46 size 36x36 texture 64x64 anchor center layer 3 id wk_ico
			text "&e&lЭльфийская Баллиста" at -90 -58 anchor center shadow scale 0.92 layer 3 id wk_title
			text "&7Роль: Скорострельный стрелок" at -90 -44 anchor center shadow scale 0.76 layer 3 id wk_role
			text "&6Цена: 50з &8| &7Апгрейды: &e95/210/360/570з" at -90 -31 anchor center shadow scale 0.72 layer 3 id wk_cost

			box at -110 -8 size 208x22 anchor center color #AA090E1A border #3338BDF8 radius 4 layer 2
			text "&7База: Урон 15 | КД 0.4с | Дальность 78" at -110 -8 anchor center shadow scale 0.76 layer 3 id wk_stats

			# Две карточки специализаций 5А и 5Б
			box at -110 30 size 208x42 anchor center color #CC17150B border #AAEAB308 radius 5 layer 2
			text "&6&l✦ Ветка 5А: Шквал" at -110 16 anchor center shadow scale 0.8 layer 3 id wk_ha
			text "&fСтреляет одновременно по 2 разным целям" at -110 34 anchor center shadow scale 0.72 layer 3 id wk_da

			box at -110 78 size 208x42 anchor center color #CC0B1824 border #AA06B6D4 radius 5 layer 2
			text "&b&l✦ Ветка 5Б: Пронзатель" at -110 64 anchor center shadow scale 0.8 layer 3 id wk_hb
			text "&f+65% урон, пробивает щиты/уворот + быстрым" at -110 82 anchor center shadow scale 0.72 layer 3 id wk_db

			# Правый единый список всех 9 башен с живым наведением
			box at 116 17 size 216x194 anchor center color #CC0D1526 border #4438BDF8 radius 7 layer 1
			list vertical at 116 17 size 208x186 anchor center row_height 22 spacing 2 header "&b&l🏰 ВСЕ БАШНИ (Наведите курсор)" align left background #55070B14 border #2238BDF8 select scrollbar layer 3 id wk_list:
				row "&e1. Баллиста" icon "td:textures/gui/tower_archer.png" right "&650з" hover_sound block.note_block.hat volume 0.3 pitch 1.2 on_hover TdWikiHover(player, 1, 1) run TdWikiSelect(player, 1, 1) keep open
				row "&62. Мортира «Вулкан»" icon "td:textures/gui/tower_cannon.png" right "&695з" hover_sound block.note_block.hat volume 0.3 pitch 1.24 on_hover TdWikiHover(player, 1, 2) run TdWikiSelect(player, 1, 2) keep open
				row "&b3. Крио-Обелиск" icon "td:textures/gui/tower_frost.png" right "&685з" hover_sound block.note_block.hat volume 0.3 pitch 1.28 on_hover TdWikiHover(player, 1, 3) run TdWikiSelect(player, 1, 3) keep open
				row "&d4. Аркан-Шпиль" icon "td:textures/gui/tower_mage.png" right "&6130з" hover_sound block.note_block.hat volume 0.3 pitch 1.32 on_hover TdWikiHover(player, 1, 4) run TdWikiSelect(player, 1, 4) keep open
				row "&b5. Плазмо-Тесла" icon "td:textures/gui/tower_tesla.png" right "&6115з" hover_sound block.note_block.hat volume 0.3 pitch 1.36 on_hover TdWikiHover(player, 1, 5) run TdWikiSelect(player, 1, 5) keep open
				row "&c6. Рейлган «Сокол»" icon "td:textures/gui/tower_sniper.png" right "&6150з" hover_sound block.note_block.hat volume 0.3 pitch 1.4 on_hover TdWikiHover(player, 1, 6) run TdWikiSelect(player, 1, 6) keep open
				row "&a7. Чумной Реактор" icon "td:textures/gui/tower_poison.png" right "&6105з" hover_sound block.note_block.hat volume 0.3 pitch 1.44 on_hover TdWikiHover(player, 1, 7) run TdWikiSelect(player, 1, 7) keep open
				row "&68. Монетный Двор" icon "td:textures/gui/tower_farm.png" right "&6140з" hover_sound block.note_block.hat volume 0.3 pitch 1.48 on_hover TdWikiHover(player, 1, 8) run TdWikiSelect(player, 1, 8) keep open
				row "&d9. Боевой Маяк" icon "td:textures/gui/tower_buffer.png" right "&6125з" hover_sound block.note_block.hat volume 0.3 pitch 1.52 on_hover TdWikiHover(player, 1, 9) run TdWikiSelect(player, 1, 9) keep open
	else:
		open screen "Tower Defense" to p:
			box at 0 0 size 460x262 anchor center color #F0080D1A gradient #F01B1028 border #FFC084FC border_width 1 radius 10 shadow blur layer 0
			box at 0 -115 size 448x22 anchor center color #FF9333EA to #FFDC2626 horizontal radius 6 layer 1
			text "&d&l👾 БЕСТИАРИЙ TD — 16 ВИДОВ ПРОТИВНИКОВ И БОССОВ" at 0 -115 anchor center shadow scale 0.92 layer 2
			button "◀ В меню" at -192 -115 size 62x16 anchor center layer 3 run TdOpenMenu(player) keep open
			button "🏆 Топ" at 196 -115 size 54x16 anchor center layer 3 run TdOpenTopGui(player) keep open

			button "&7🏰 Башни и 5★ (9)" at -64 -91 size 124x16 anchor center layer 3 run TdOpenWikiGui(player, 1, 1) keep open
			button "&d&l▸ 👾 Бестиарий врагов (16)" at 68 -91 size 132x16 anchor center layer 3 run TdOpenWikiGui(player, 2, 1) keep open

			# Левая карточка досье моба/босса
			box at -110 17 size 222x194 anchor center color #CC120D24 border #55C084FC radius 7 layer 1
			box at -188 -46 size 46x46 anchor center color #EE1A1230 border #AAC084FC radius 6 layer 2
			image "td:textures/gui/mob_slime.png" at -188 -46 size 36x36 texture 64x64 anchor center layer 3 id wk_ico
			text "&a&lЗелёный Слайм" at -90 -58 anchor center shadow scale 0.92 layer 3 id wk_title
			text "&7Класс: Базовый пехотинец" at -90 -44 anchor center shadow scale 0.76 layer 3 id wk_role
			text "&7Урон базе: &c-1 HP &8| &7Награда: &6Базовая" at -90 -31 anchor center shadow scale 0.72 layer 3 id wk_cost

			box at -110 -8 size 208x22 anchor center color #AA090E1A border #33C084FC radius 4 layer 2
			text "&7Множитель HP: x1.00 | Скорость: Обычная" at -110 -8 anchor center shadow scale 0.76 layer 3 id wk_stats

			box at -110 30 size 208x42 anchor center color #CC1A1026 border #AAEF4444 radius 5 layer 2
			text "&c&l⚠ ОСОБЕННОСТИ И УГРОЗА" at -110 16 anchor center shadow scale 0.8 layer 3 id wk_ha
			text "&fНет особых сопротивлений" at -110 34 anchor center shadow scale 0.72 layer 3 id wk_da

			box at -110 78 size 208x42 anchor center color #CC0C1D18 border #AA22C55E radius 5 layer 2
			text "&a&l💡 ЧЕМ КОНТРИТЬ (ТАКТИКА)" at -110 64 anchor center shadow scale 0.8 layer 3 id wk_hb
			text "&fЛюбые стартовые башни; копите на Банк" at -110 82 anchor center shadow scale 0.72 layer 3 id wk_db

			# Правый единый список всех 16 врагов и боссов
			box at 116 17 size 216x194 anchor center color #CC120D24 border #44C084FC radius 7 layer 1
			list vertical at 116 17 size 208x186 anchor center row_height 20 spacing 2 header "&d&l👾 ВСЕ МОБЫ И БОССЫ (16)" align left background #55070B14 border #22C084FC select scrollbar layer 3 id wk_list:
				row "&a1. Зелёный Слайм" icon "td:textures/gui/mob_slime.png" right "&7x1.0 HP" hover_sound block.note_block.hat volume 0.28 pitch 1.2 on_hover TdWikiHover(player, 2, 1) run TdWikiSelect(player, 2, 1) keep open
				row "&e2. Гоблин-налётчик" icon "td:textures/gui/mob_goblin.png" badge "БЫСТР" badge_color #EAB308 hover_sound block.note_block.hat volume 0.28 pitch 1.25 on_hover TdWikiHover(player, 2, 2) run TdWikiSelect(player, 2, 2) keep open
				row "&23. Боевой Орк" icon "td:textures/gui/mob_orc.png" right "&7x1.18 HP" hover_sound block.note_block.hat volume 0.28 pitch 1.15 on_hover TdWikiHover(player, 2, 3) run TdWikiSelect(player, 2, 3) keep open
				row "&c4. Пещерный Паук" icon "td:textures/gui/mob_spider.png" badge "РОЙ" badge_color #EF4444 hover_sound block.note_block.hat volume 0.28 pitch 1.3 on_hover TdWikiHover(player, 2, 4) run TdWikiSelect(player, 2, 4) keep open
				row "&75. Тёмный Рыцарь" icon "td:textures/gui/mob_knight.png" right "&7x1.38 HP" hover_sound block.note_block.hat volume 0.28 pitch 1.1 on_hover TdWikiHover(player, 2, 5) run TdWikiSelect(player, 2, 5) keep open
				row "&b6. Призрак" icon "td:textures/gui/mob_ghost.png" badge "БЫСТР" badge_color #38BDF8 hover_sound block.note_block.hat volume 0.28 pitch 1.35 on_hover TdWikiHover(player, 2, 6) run TdWikiSelect(player, 2, 6) keep open
				row "&57. Некромант" icon "td:textures/gui/mob_necromancer.png" badge "РЕГЕН" badge_color #A855F7 hover_sound block.note_block.hat volume 0.28 pitch 1.2 on_hover TdWikiHover(player, 2, 7) run TdWikiSelect(player, 2, 7) keep open
				row "&68. Ифрит" icon "td:textures/gui/mob_blaze.png" badge "ИММУН" badge_color #F97316 hover_sound block.note_block.hat volume 0.28 pitch 1.25 on_hover TdWikiHover(player, 2, 8) run TdWikiSelect(player, 2, 8) keep open
				row "&d9. Теневой Ассасин" icon "td:textures/gui/mob_assassin.png" badge "УКЛОН" badge_color #D946EF hover_sound block.note_block.hat volume 0.28 pitch 1.4 on_hover TdWikiHover(player, 2, 9) run TdWikiSelect(player, 2, 9) keep open
				row "&f10. Железный Голем" icon "td:textures/gui/mob_golem.png" badge "ТАНК" badge_color #64748B hover_sound block.note_block.hat volume 0.28 pitch 0.95 on_hover TdWikiHover(player, 2, 10) run TdWikiSelect(player, 2, 10) keep open
				row "&b11. Храмовник Эгиды" icon "td:textures/gui/mob_paladin.png" badge "ЩИТ" badge_color #0EA5E9 hover_sound block.note_block.hat volume 0.28 pitch 1.15 on_hover TdWikiHover(player, 2, 11) run TdWikiSelect(player, 2, 11) keep open
				row "&412. Разоритель" icon "td:textures/gui/mob_ravager.png" badge "-2 HP" badge_color #DC2626 hover_sound block.note_block.hat volume 0.28 pitch 0.9 on_hover TdWikiHover(player, 2, 12) run TdWikiSelect(player, 2, 12) keep open
				row "&513. Вестник Бездны" icon "td:textures/gui/mob_voidwalker.png" badge "ЭЛИТА" badge_color #7C3AED hover_sound block.note_block.hat volume 0.28 pitch 1.3 on_hover TdWikiHover(player, 2, 13) run TdWikiSelect(player, 2, 13) keep open
				separator "&c☠ БОССЫ КАМПАНИИ"
				row "&c14. Архидемон" icon "td:textures/gui/mob_boss.png" badge "БОСС" badge_color #EF4444 hover_sound block.note_block.bass volume 0.35 pitch 0.9 on_hover TdWikiHover(player, 2, 14) run TdWikiSelect(player, 2, 14) keep open
				row "&b15. Император Стужи" icon "td:textures/gui/mob_iceboss.png" badge "БОСС" badge_color #0284C7 hover_sound block.note_block.bass volume 0.35 pitch 0.85 on_hover TdWikiHover(player, 2, 15) run TdWikiSelect(player, 2, 15) keep open
				row "&416. Владыка Края" icon "td:textures/gui/mob_megaboss.png" badge "ФИНАЛ" badge_color #991B1B hover_sound block.note_block.bass volume 0.4 pitch 0.75 on_hover TdWikiHover(player, 2, 16) run TdWikiSelect(player, 2, 16) keep open
	play sound ui.button.click to p with volume 0.4 pitch 1.3
	TdRefreshWikiCard(p, tab, idx)

function TdWikiHover(p: player, tab: number, idx: number):
	if {-td-wtab::%p%} is not tab:
		stop
	if {-td-widx::%p%} is idx:
		stop
	set {-td-widx::%p%} to idx
	TdRefreshWikiCard(p, tab, idx)

function TdWikiSelect(p: player, tab: number, idx: number):
	set {-td-widx::%p%} to idx
	play sound ui.button.click to p with volume 0.35 pitch 1.35
	TdRefreshWikiCard(p, tab, idx)

function TdRefreshWikiCard(p: player, tab: number, idx: number):
	if tab is 1:
		TdLoadEvoMeta(idx)
		set {-ico} to "td:textures/gui/tower_archer.png"
		set {-tit} to "&e&l1. Эльфийская Баллиста"
		set {-rol} to "&7Роль: Скорострельный стрелок"
		set {-cst} to "&6Цена: 50з &8| &7Апгрейды: &e95/210/360/570з"
		set {-sts} to "&7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальность: &b78"
		if idx is 2:
			set {-ico} to "td:textures/gui/tower_cannon.png"
			set {-tit} to "&6&l2. Мортира «Вулкан»"
			set {-rol} to "&7Роль: Тяжёлая артиллерия (AoE)"
			set {-cst} to "&6Цена: 95з &8| &7Апгрейды: &e95/210/360/570з"
			set {-sts} to "&7Урон: &f36 (Сплеш) &8| &7КД: &e1.0с &8| &7Дальн: &b74"
		else if idx is 3:
			set {-ico} to "td:textures/gui/tower_frost.png"
			set {-tit} to "&b&l3. Крио-Обелиск"
			set {-rol} to "&7Роль: Крио-контроль всей области"
			set {-cst} to "&6Цена: 85з &8| &7Апгрейды: &e95/210/360/570з"
			set {-sts} to "&7Аура: &b8 ур. + 40%% слоу &8| &7Радиус: &b76"
		else if idx is 4:
			set {-ico} to "td:textures/gui/tower_mage.png"
			set {-tit} to "&d&l4. Аркан-Шпиль"
			set {-rol} to "&7Роль: Магический истребитель элиты"
			set {-cst} to "&6Цена: 130з &8| &7Апгрейды: &e95/210/360/570з"
			set {-sts} to "&7Урон: &f32 (Точный) &8| &7КД: &a0.6с &8| &7Дальн: &b106"
		else if idx is 5:
			set {-ico} to "td:textures/gui/tower_tesla.png"
			set {-tit} to "&b&l5. Плазмо-Тесла"
			set {-rol} to "&7Роль: Цепная молния и анти-щит"
			set {-cst} to "&6Цена: 115з &8| &7Апгрейды: &e95/210/360/570з"
			set {-sts} to "&7Урон: &f20 (3 цели) &8| &7КД: &a0.6с &8| &7Дальн: &b86"
		else if idx is 6:
			set {-ico} to "td:textures/gui/tower_sniper.png"
			set {-tit} to "&c&l6. Рейлган «Сокол»"
			set {-rol} to "&7Роль: Дальнобойный снайпер-критовик"
			set {-cst} to "&6Цена: 150з &8| &7Апгрейды: &e95/210/360/570з"
			set {-sts} to "&7Урон: &f56 (Крит 25%%) &8| &7КД: &e1.2с &8| &7Дальн: &b172"
		else if idx is 7:
			set {-ico} to "td:textures/gui/tower_poison.png"
			set {-tit} to "&a&l7. Чумной Реактор"
			set {-rol} to "&7Роль: Кислотный периодический урон"
			set {-cst} to "&6Цена: 105з &8| &7Апгрейды: &e95/210/360/570з"
			set {-sts} to "&7Урон: &f12 + Кислота 10т &8| &7Дальность: &b80"
		else if idx is 8:
			set {-ico} to "td:textures/gui/tower_farm.png"
			set {-tit} to "&6&l8. Монетный Двор"
			set {-rol} to "&7Роль: Экономика и инвестиции"
			set {-cst} to "&6Цена: 140з &8| &7Окупаемость: &a~3-4 волны"
			set {-sts} to "&7Доход: &6+28 / +50 / +80 / +120з &7в конце волны"
		else if idx is 9:
			set {-ico} to "td:textures/gui/tower_buffer.png"
			set {-tit} to "&d&l9. Боевой Маяк"
			set {-rol} to "&7Роль: Командный баффер соседних башен"
			set {-cst} to "&6Цена: 125з &8| &7Усиливает все башни вокруг!"
			set {-sts} to "&7Аура: &d+18..42%% урона &8| &7Радиус: &b68+"

		set image of screen element "wk_ico" for p to {-ico}
		set text of screen element "wk_title" for p to {-tit}
		set text of screen element "wk_role" for p to {-rol}
		set text of screen element "wk_cost" for p to {-cst}
		set text of screen element "wk_stats" for p to {-sts}
		set text of screen element "wk_ha" for p to "&6&l✦ %{-ea-name}%"
		set text of screen element "wk_da" for p to {-ea-desc}
		set text of screen element "wk_hb" for p to "&b&l✦ %{-eb-name}%"
		set text of screen element "wk_db" for p to {-eb-desc}
		stop

	# Вкладка 2: Бестиарий 16 врагов и боссов
	set {-ico} to "td:textures/gui/mob_slime.png"
	set {-tit} to "&a&lЗелёный Слайм"
	set {-rol} to "&7Волны: 1, 14, 27... | Обычный враг"
	set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6Базовая"
	set {-sts} to "&7Здоровье: &ax1.00 &8| &7Скорость: &fОбычная (6.4)"
	set {-da} to "&fБазовый противник без брони%nl%&fи особых способностей"
	set {-db} to "&fЭффективны Баллиста и ранний%nl%&6Монетный Двор &fдля разгона экономики"
	if idx is 2:
		set {-ico} to "td:textures/gui/mob_goblin.png"
		set {-tit} to "&e&lГоблин-налётчик"
		set {-rol} to "&7Волны: 2, 15, 28... | Спринтер"
		set {-sts} to "&7Здоровье: &ex0.72 &8| &7Скорость: &cВысокая (+2.6!)"
		set {-da} to "&fБежит плотной группой с малым%nl%&fинтервалом спавна (2 тика)"
		set {-db} to "&bКрио-Обелиск &fили приоритет цели%nl%&b«Быстрый» [T] &fу Баллисты 5Б!"
	else if idx is 3:
		set {-ico} to "td:textures/gui/mob_orc.png"
		set {-tit} to "&2&lБоевой Орк"
		set {-rol} to "&7Волны: 3, 16, 29... | Пехота"
		set {-sts} to "&7Здоровье: &ex1.18 &8| &7Скорость: &fОбычная"
		set {-da} to "&fКрепкий боец ближнего штурма%nl%&fс увеличенным запасом HP"
		set {-db} to "&6Мортира &fи &aЧумной Реактор%nl%&fлегко сжигают плотный строй"
	else if idx is 4:
		set {-ico} to "td:textures/gui/mob_spider.png"
		set {-tit} to "&c&lПещерный Паук"
		set {-rol} to "&7Волны: 4, 17, 30... | Быстрый рой"
		set {-sts} to "&7Здоровье: &ex0.82 &8| &7Скорость: &cБыстрая (+2.2)"
		set {-da} to "&fСтремительный рой — легко%nl%&fпроскакивает одиночные снайперки"
		set {-db} to "&bПлазмо-Тесла &f(цепь по рою)%nl%&fи сплеш &6Мортиры"
	else if idx is 5:
		set {-ico} to "td:textures/gui/mob_knight.png"
		set {-tit} to "&7&lТёмный Рыцарь"
		set {-rol} to "&7Волны: 5*, 18, 31... | Тяжёлый латник"
		set {-sts} to "&7Здоровье: &cx1.38 &8| &7Скорость: &7Медленная (-0.6)"
		set {-da} to "&fВнушительный запас здоровья,%nl%&fприкрывает быстрых врагов сзади"
		set {-db} to "&dАркан-Шпиль &fи фокус &cМакс.HP [T]%nl%&fна дальнобойных башнях"
	else if idx is 6:
		set {-ico} to "td:textures/gui/mob_ghost.png"
		set {-tit} to "&b&lПризрак"
		set {-rol} to "&7Волны: 6, 19, 32... | Фантом"
		set {-sts} to "&7Здоровье: &ex0.88 &8| &7Скорость: &bБыстрая (+1.9)"
		set {-da} to "&fВысокая скорость перемещения%nl%&fпо прямым участкам карты"
		set {-db} to "&bКрио-Обелиск 5Б &f(+30%% урона)%nl%&fв связке с Баллистой 5А"
	else if idx is 7:
		set {-ico} to "td:textures/gui/mob_necromancer.png"
		set {-tit} to "&5&lНекромант"
		set {-rol} to "&7Волны: 7, 20*, 33... | Тёмный маг"
		set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6+4з бонус"
		set {-sts} to "&7Здоровье: &ex1.12 &8| &dРегенерация: 3.5%% HP/тик!"
		set {-da} to "&dПостоянно лечит себя &fв пути —%nl%&fслабый урон не может его добить!"
		set {-db} to "&bТесла 5Б (Сверхпроводник) &fполностью%nl%&fотключает регенерацию навсегда!"
	else if idx is 8:
		set {-ico} to "td:textures/gui/mob_blaze.png"
		set {-tit} to "&6&lОгненный Ифрит"
		set {-rol} to "&7Волны: 8, 21, 34... | Элементаль"
		set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6+4з бонус"
		set {-sts} to "&7Здоровье: &ex1.08 &8| &6Иммунитет к замедлению!"
		set {-da} to "&6Полный иммунитет &fк замедлению%nl%&fи заморозке Крио-Обелиска!"
		set {-db} to "&cРейлган &fи &dАркан-Шпиль &fпод%nl%&fаурой Боевого Маяка"
	else if idx is 9:
		set {-ico} to "td:textures/gui/mob_assassin.png"
		set {-tit} to "&d&lТеневой Ассасин"
		set {-rol} to "&7Волны: 9, 22, 35... | Убийца"
		set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6+5з бонус"
		set {-sts} to "&7Скорость: &c+2.8 &8| &dУклонение: 25%% от стрел!"
		set {-da} to "&dУворачивается от 25%% &fобычных выстрелов%nl%&fи молниеносно прорывает оборону!"
		set {-db} to "&bМаяк 5Б (Радар)&f, &bБаллиста 5Б&f,%nl%&dМаги&f, &bТесла &fили &6Мортира &7(не мажут!)"
	else if idx is 10:
		set {-ico} to "td:textures/gui/mob_golem.png"
		set {-tit} to "&f&lЖелезный Голем"
		set {-rol} to "&7Волны: 10*, 23, 36... | Сверхтанк"
		set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6+6з бонус"
		set {-sts} to "&7Здоровье: &cx1.72! &8| &7Скорость: &7Тяжёлая (-1.3)"
		set {-da} to "&fОгромный запас здоровья — впитывает%nl%&fвыстрелы башен вместо бегунов"
		set {-db} to "&cРейлган 5А (Казнь <22%% HP) &fи%nl%&bКрио-Обелиск 5Б &f(+30%% урона)"
	else if idx is 11:
		set {-ico} to "td:textures/gui/mob_paladin.png"
		set {-tit} to "&b&lХрамовник Эгиды"
		set {-rol} to "&7Волны: 11, 24, 37... | Щитоносец"
		set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6+6з бонус"
		set {-sts} to "&7Здоровье: &cx1.35 &8| &bЭнергощит: -35%% урона!"
		set {-da} to "&bПоглощает 35%% &fвсего прямого урона%nl%&fпока активен энергетический щит!"
		set {-db} to "&bТесла 5Б &fсжигает щит навсегда!%nl%&bБаллиста 5Б &fи &bРейлган 5Б &fбьют сквозь щит!"
	else if idx is 12:
		set {-ico} to "td:textures/gui/mob_ravager.png"
		set {-tit} to "&4&lРазоритель"
		set {-rol} to "&7Волны: 12, 25*, 38... | Осадный зверь"
		set {-cst} to "&7Урон базе: &c&l-2 HP! &8| &7Награда: &6+8з бонус"
		set {-sts} to "&7Здоровье: &4x1.85!! &8| &7Скорость: &7Осадная (-0.8)"
		set {-da} to "&cСамый жирный обычный моб &fв игре,%nl%&fпрорыв отнимает сразу &c2 HP базы!"
		set {-db} to "&dАркан 5Б (Отброс назад)&f, &6Мортира 5Б%nl%&f(стан) и &aЧумной Реактор 5Б"
	else if idx is 13:
		set {-ico} to "td:textures/gui/mob_voidwalker.png"
		set {-tit} to "&5&lВестник Бездны"
		set {-rol} to "&7Волны: 13, 26, 39... | Элита Бездны"
		set {-cst} to "&7Урон базе: &c-1 HP &8| &7Награда: &6+9з бонус"
		set {-sts} to "&7HP: &cx1.35 &8| &dУворот 15%% + Реген 1.5%%/тик"
		set {-da} to "&dКомбинирует скорость, регенерацию%nl%&dи уклонение &fодновременно!"
		set {-db} to "&bТесла 5Б &f(снимает реген) +%nl%&bМаяк 5Б &f(100%% меткость башен)"
	else if idx is 14:
		set {-ico} to "td:textures/gui/mob_boss.png"
		set {-tit} to "&c&l☠ БОСС: Архидемон"
		set {-rol} to "&7Каждые 5 волн (5, 10...) | Босс Ада"
		set {-cst} to "&7Урон базе: &4&l-5 HP! &8| &7Награда: &6165..390з"
		set {-sts} to "&7Огромное HP &8| &cНельзя заморозить / отбросить"
		set {-da} to "&cПрорыв отнимает 5 HP базы!%nl%&fНа Хроно-Нексусе лечит 5%% HP в порталах"
		set {-db} to "&dАркан-Шпиль 5А &f(x2.2 Боссам + 5%% HP)%nl%&fс приоритетом &cМакс.HP [T]!"
	else if idx is 15:
		set {-ico} to "td:textures/gui/mob_iceboss.png"
		set {-tit} to "&b&l☠ БОСС: Император Стужи"
		set {-rol} to "&7Волны 15, 25... | Ледяной Титан"
		set {-cst} to "&7Урон базе: &4&l-5 HP! &8| &7Награда: &6315..600з+"
		set {-sts} to "&7Здоровье Босса: &bx1.15 &8| &7Высокая броня"
		set {-da} to "&bУсиленный Босс второй половины%nl%&fкампании с гигантским запасом HP"
		set {-db} to "&bКрио-Обелиск 5Б &f(+30%% урона по боссу!)%nl%&f+ &cРейлган 5Б (Гаусс-Калибр)"
	else if idx is 16:
		set {-ico} to "td:textures/gui/mob_megaboss.png"
		set {-tit} to "&4&l☠ МЕГА-БОСС: Владыка Края"
		set {-rol} to "&7Финал кампании и Бесконечный режим ∞"
		set {-cst} to "&7Урон базе: &4&l-5 HP! &8| &7Награда: &6Мега-куш"
		set {-sts} to "&7Здоровье Босса: &4x1.40!! &8| &7Повелитель Бездны"
		set {-da} to "&4Абсолютное испытание вашей обороны.%nl%&fВ режиме ∞ масштабируется без предела!"
		set {-db} to "&6Комбинация Знамени 5А + Радара 5Б&f,%nl%&dАрканов 5А &fи &bКрио 5Б (+30%% урона)!"

	set image of screen element "wk_ico" for p to {-ico}
	set text of screen element "wk_title" for p to {-tit}
	set text of screen element "wk_role" for p to {-rol}
	set text of screen element "wk_cost" for p to {-cst}
	set text of screen element "wk_stats" for p to {-sts}
	set text of screen element "wk_ha" for p to "&c&l⚠ ОСОБЕННОСТИ И УГРОЗА"
	set text of screen element "wk_da" for p to {-da}
	set text of screen element "wk_hb" for p to "&a&l💡 ЧЕМ КОНТРИТЬ (ТАКТИКА)"
	set text of screen element "wk_db" for p to {-db}

# ==========================================================
#  ЗАПУСК ИГРЫ (1..4 ИГРОКА, 6 КАРТ, БЕСКОНЕЧНЫЙ РЕЖИМ)
# ==========================================================

function TdRestartCurrent(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	TdStartGame({-g})

function TdContinueEndless(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	if {-td-over::%{-g}%} is not 1 or {-td-hp::%{-g}%} <= 0:
		stop
	if {-td-endless::%{-g}%} is 1:
		stop
	set {-td-endless::%{-g}%} to 1
	set {-td-maxw::%{-g}%} to 999
	set {-td-over::%{-g}%} to 0
	TdSyncHide({-g}, "end_title")
	TdSyncHide({-g}, "end_sub")
	TdSyncHide({-g}, "end_endless_btn")
	TdSyncSound({-g}, "block.end_portal.spawn", 0.45, 1.35)
	TdLog({-g}, "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ!")
	set {-nextw} to {-td-wave::%{-g}%} + 1
	TdSyncStatus({-g}, "&d&l∞ Бесконечный режим активирован! &7Жмите &aСтарт/Space &7для волны %{-nextw}%!")
	TdSyncHud({-g})

function TdStartGame(host: player):
	if {-td-map::%host%} is not set:
		set {-td-map::%host%} to 1
	if {-td-diff::%host%} is not set:
		set {-td-diff::%host%} to 2
	set {-m} to {-td-map::%host%}
	set {-d} to {-td-diff::%host%}

	clear {-tmp-team::*}
	add %host% to {-tmp-team::*}
	loop {-td-team::%host%::*}:
		set {-cand} to %loop-value%
		if {-cand} is not %host% and {-cand} is online:
			if size of {-tmp-team::*} < 4:
				add {-cand} to {-tmp-team::*}
	clear {-td-team::%host%::*}
	clear {-td-online::%host%::*}
	loop {-tmp-team::*}:
		add %loop-value% to {-td-team::%host%::*}
		add %loop-value% to {-td-online::%host%::*}

	set {-td-active::%host%} to 1
	set {-td-over::%host%} to 0
	set {-td-wave::%host%} to 0
	set {-td-score::%host%} to 0
	set {-td-speed::%host%} to 1
	set {-td-sub::%host%} to 0
	set {-td-auto::%host%} to 0
	set {-td-auto-cd::%host%} to 0
	set {-td-in-wave::%host%} to 0
	set {-td-to-spawn::%host%} to 0
	set {-td-spawn-boss::%host%} to 0
	set {-td-spawn-cd::%host%} to 0
	set {-td-boss-vis::%host%} to 0
	set {-td-tmax::%host%} to 0
	set {-td-prcnt::%host%} to 0
	set {-td-tp-scd::%host%} to 0
	set {-td-endless::%host%} to 0

	if {-d} is 1:
		set {-td-maxw::%host%} to 10
		set {-sgold} to 140
		set {-td-hp::%host%} to 15
	else if {-d} is 2:
		set {-td-maxw::%host%} to 20
		set {-sgold} to 120
		set {-td-hp::%host%} to 10
	else if {-d} is 3:
		set {-td-maxw::%host%} to 30
		set {-sgold} to 110
		set {-td-hp::%host%} to 8
	else:
		set {-td-endless::%host%} to 1
		set {-td-maxw::%host%} to 999
		set {-sgold} to 125
		set {-td-hp::%host%} to 10

	if {-m} is 1:
		add 20 to {-sgold}

	clear {-td-log::%host%::*}
	set {-td-log::%host%::1} to "&7Ждём 1-ю волну..."
	set {-td-log::%host%::2} to "&b[T] &7— приоритет цели"
	set {-td-log::%host%::3} to "&64★→5★ &7— ветки А и Б!"

	clear {-td-grid::%host%::*}
	loop 32 times:
		set {-i} to %loop-number%
		set {-td-ta::%host%::%{-i}%} to 0
		set {-td-tt::%host%::%{-i}%} to 0
		set {-td-tl::%host%::%{-i}%} to 0
		set {-td-tevo::%host%::%{-i}%} to 0
		set {-td-tprio::%host%::%{-i}%} to 1
		set {-td-tcd::%host%::%{-i}%} to 0
		set {-td-tcost::%host%::%{-i}%} to 0
		set {-td-tbuff::%host%::%{-i}%} to 1.0
		set {-td-trngb::%host%::%{-i}%} to 1.0
		set {-td-tfast::%host%::%{-i}%} to 0
		set {-td-ttrue::%host%::%{-i}%} to 0
		set {-td-towner::%host%::%{-i}%} to ""

	loop 12 times:
		set {-i} to %loop-number%
		set {-td-ea::%host%::%{-i}%} to 0
		set {-td-eboss::%host%::%{-i}%} to 0
		set {-td-eslow::%host%::%{-i}%} to 0
		set {-td-efreeze::%host%::%{-i}%} to 0
		set {-td-ebrittle::%host%::%{-i}%} to 0
		set {-td-eburn::%host%::%{-i}%} to 0
		set {-td-epoison::%host%::%{-i}%} to 0
		set {-td-epop::%host%::%{-i}%} to 0
		set {-td-eregen::%host%::%{-i}%} to 0
		set {-td-eimm::%host%::%{-i}%} to 0
		set {-td-edodge::%host%::%{-i}%} to 0
		set {-td-eshield::%host%::%{-i}%} to 0

	loop 6 times:
		set {-i} to %loop-number%
		set {-td-pra::%host%::%{-i}%} to 0

	TdLoadWaypoints(host, {-m})
	TdInitBlocked(host, {-m})

	loop {-td-team::%host%::*}:
		set {-tp} to %loop-value%
		set {-td-host::%{-tp}%} to %host%
		set {-td-gold::%{-tp}%} to {-sgold}
		set {-td-tool::%{-tp}%} to 0
		set {-td-sell::%{-tp}%} to 0
		set {-td-prio-m::%{-tp}%} to 0
		set {-td-evo-tid::%{-tp}%} to 0
		set {-td-cur-on::%{-tp}%} to 1
		if {-m} is 1:
			TdOpenMap1({-tp})
		else if {-m} is 2:
			TdOpenMap2({-tp})
		else if {-m} is 3:
			TdOpenMap3({-tp})
		else if {-m} is 4:
			TdOpenMap4({-tp})
		else if {-m} is 5:
			TdOpenMap5({-tp})
		else:
			TdOpenMap6({-tp})

	TdSyncHud(host)
	TdLog(host, "&a▶ Матч начался!")
	if {-td-endless::%host%} is 1:
		TdLog(host, "&d∞ Режим: Бесконечный!")
	if {-m} is 6:
		TdLog(host, "&b🌀 Порталы А и Б активны!")

function TdLoadWaypoints(g: player, mapId: number):
	clear {-td-wptp::%g%::*}
	if mapId is 1:
		set {-td-wpcnt::%g%} to 6
		set {-td-wpx::%g%::1} to -221
		set {-td-wpy::%g%::1} to -63
		set {-td-wpx::%g%::2} to 65
		set {-td-wpy::%g%::2} to -63
		set {-td-wpx::%g%::3} to 65
		set {-td-wpy::%g%::3} to -19
		set {-td-wpx::%g%::4} to -177
		set {-td-wpy::%g%::4} to -19
		set {-td-wpx::%g%::5} to -177
		set {-td-wpy::%g%::5} to 47
		set {-td-wpx::%g%::6} to 109
		set {-td-wpy::%g%::6} to 47
	else if mapId is 2:
		set {-td-wpcnt::%g%} to 8
		set {-td-wpx::%g%::1} to -221
		set {-td-wpy::%g%::1} to -85
		set {-td-wpx::%g%::2} to -133
		set {-td-wpy::%g%::2} to -85
		set {-td-wpx::%g%::3} to -133
		set {-td-wpy::%g%::3} to 47
		set {-td-wpx::%g%::4} to -23
		set {-td-wpy::%g%::4} to 47
		set {-td-wpx::%g%::5} to -23
		set {-td-wpy::%g%::5} to -63
		set {-td-wpx::%g%::6} to 65
		set {-td-wpy::%g%::6} to -63
		set {-td-wpx::%g%::7} to 65
		set {-td-wpy::%g%::7} to 25
		set {-td-wpx::%g%::8} to 109
		set {-td-wpy::%g%::8} to 25
	else if mapId is 3:
		set {-td-wpcnt::%g%} to 8
		set {-td-wpx::%g%::1} to -221
		set {-td-wpy::%g%::1} to 3
		set {-td-wpx::%g%::2} to -155
		set {-td-wpy::%g%::2} to 3
		set {-td-wpx::%g%::3} to -155
		set {-td-wpy::%g%::3} to -63
		set {-td-wpx::%g%::4} to -67
		set {-td-wpy::%g%::4} to -63
		set {-td-wpx::%g%::5} to -67
		set {-td-wpy::%g%::5} to 47
		set {-td-wpx::%g%::6} to 21
		set {-td-wpy::%g%::6} to 47
		set {-td-wpx::%g%::7} to 21
		set {-td-wpy::%g%::7} to -41
		set {-td-wpx::%g%::8} to 109
		set {-td-wpy::%g%::8} to -41
	else if mapId is 4:
		set {-td-wpcnt::%g%} to 8
		set {-td-wpx::%g%::1} to -221
		set {-td-wpy::%g%::1} to -41
		set {-td-wpx::%g%::2} to -111
		set {-td-wpy::%g%::2} to -41
		set {-td-wpx::%g%::3} to -111
		set {-td-wpy::%g%::3} to -85
		set {-td-wpx::%g%::4} to -1
		set {-td-wpy::%g%::4} to -85
		set {-td-wpx::%g%::5} to -1
		set {-td-wpy::%g%::5} to 69
		set {-td-wpx::%g%::6} to 65
		set {-td-wpy::%g%::6} to 69
		set {-td-wpx::%g%::7} to 65
		set {-td-wpy::%g%::7} to -19
		set {-td-wpx::%g%::8} to 109
		set {-td-wpy::%g%::8} to -19
	else if mapId is 5:
		set {-td-wpcnt::%g%} to 8
		set {-td-wpx::%g%::1} to -221
		set {-td-wpy::%g%::1} to -19
		set {-td-wpx::%g%::2} to -133
		set {-td-wpy::%g%::2} to -19
		set {-td-wpx::%g%::3} to -133
		set {-td-wpy::%g%::3} to 25
		set {-td-wpx::%g%::4} to -45
		set {-td-wpy::%g%::4} to 25
		set {-td-wpx::%g%::5} to -45
		set {-td-wpy::%g%::5} to -41
		set {-td-wpx::%g%::6} to 21
		set {-td-wpy::%g%::6} to -41
		set {-td-wpx::%g%::7} to 21
		set {-td-wpy::%g%::7} to 3
		set {-td-wpx::%g%::8} to 109
		set {-td-wpy::%g%::8} to 3
	else if mapId is 6:
		# Карта 6: Хроно-Нексус — 3 изолированных острова, 2 пары телепортаторов и ЦЕНТРАЛЬНАЯ БАЗА!
		set {-td-wpcnt::%g%} to 12
		set {-td-wpx::%g%::1} to -221
		set {-td-wpy::%g%::1} to 47
		set {-td-wpx::%g%::2} to -133
		set {-td-wpy::%g%::2} to 47
		set {-td-wpx::%g%::3} to -133
		set {-td-wpy::%g%::3} to 3
		set {-td-wpx::%g%::4} to -199
		set {-td-wpy::%g%::4} to 3
		set {-td-wptp::%g%::4} to 1
		set {-td-wpx::%g%::5} to 87
		set {-td-wpy::%g%::5} to 47
		set {-td-wpx::%g%::6} to 87
		set {-td-wpy::%g%::6} to -63
		set {-td-wpx::%g%::7} to -1
		set {-td-wpy::%g%::7} to -63
		set {-td-wpx::%g%::8} to -1
		set {-td-wpy::%g%::8} to -19
		set {-td-wptp::%g%::8} to 2
		set {-td-wpx::%g%::9} to -177
		set {-td-wpy::%g%::9} to -63
		set {-td-wpx::%g%::10} to -67
		set {-td-wpy::%g%::10} to -63
		set {-td-wpx::%g%::11} to -67
		set {-td-wpy::%g%::11} to 47
		set {-td-wpx::%g%::12} to 21
		set {-td-wpy::%g%::12} to 47

function TdInitBlocked(g: player, mapId: number):
	clear {-td-blk::%g%::*}
	if mapId is 4:
		set {-td-blk::%g%::1_0} to 1
		set {-td-blk::%g%::2_0} to 1
		set {-td-blk::%g%::2_4} to 1
		set {-td-blk::%g%::3_4} to 1
		set {-td-blk::%g%::3_5} to 1
		set {-td-blk::%g%::4_6} to 1
		set {-td-blk::%g%::5_6} to 1
		set {-td-blk::%g%::6_2} to 1
		set {-td-blk::%g%::6_4} to 1
		set {-td-blk::%g%::7_4} to 1
		set {-td-blk::%g%::7_5} to 1
		set {-td-blk::%g%::8_2} to 1
		set {-td-blk::%g%::8_3} to 1
		set {-td-blk::%g%::11_2} to 1
		set {-td-blk::%g%::11_3} to 1
		set {-td-blk::%g%::12_1} to 1
		set {-td-blk::%g%::14_5} to 1
		set {-td-blk::%g%::14_6} to 1
	else if mapId is 5:
		set {-td-blk::%g%::0_0} to 1
		set {-td-blk::%g%::0_1} to 1
		set {-td-blk::%g%::0_2} to 1
		set {-td-blk::%g%::0_5} to 1
		set {-td-blk::%g%::0_6} to 1
		set {-td-blk::%g%::0_7} to 1
		set {-td-blk::%g%::1_0} to 1
		set {-td-blk::%g%::1_1} to 1
		set {-td-blk::%g%::1_5} to 1
		set {-td-blk::%g%::1_6} to 1
		set {-td-blk::%g%::1_7} to 1
		set {-td-blk::%g%::2_0} to 1
		set {-td-blk::%g%::2_6} to 1
		set {-td-blk::%g%::2_7} to 1
		set {-td-blk::%g%::5_0} to 1
		set {-td-blk::%g%::5_1} to 1
		set {-td-blk::%g%::5_7} to 1
		set {-td-blk::%g%::6_0} to 1
		set {-td-blk::%g%::6_1} to 1
		set {-td-blk::%g%::6_7} to 1
		set {-td-blk::%g%::7_0} to 1
		set {-td-blk::%g%::7_7} to 1
		set {-td-blk::%g%::9_6} to 1
		set {-td-blk::%g%::9_7} to 1
		set {-td-blk::%g%::10_6} to 1
		set {-td-blk::%g%::13_0} to 1
		set {-td-blk::%g%::14_0} to 1
		set {-td-blk::%g%::14_6} to 1
		set {-td-blk::%g%::15_0} to 1
		set {-td-blk::%g%::15_6} to 1
	else if mapId is 6:
		set {-td-blk::%g%::0_0} to 1
		set {-td-blk::%g%::0_1} to 1
		set {-td-blk::%g%::1_2} to 1
		set {-td-blk::%g%::2_2} to 1
		set {-td-blk::%g%::5_3} to 1
		set {-td-blk::%g%::5_4} to 1
		set {-td-blk::%g%::5_5} to 1
		set {-td-blk::%g%::5_6} to 1
		set {-td-blk::%g%::5_7} to 1
		set {-td-blk::%g%::8_0} to 1
		set {-td-blk::%g%::8_1} to 1
		set {-td-blk::%g%::8_2} to 1
		set {-td-blk::%g%::9_4} to 1
		set {-td-blk::%g%::10_4} to 1
		set {-td-blk::%g%::12_5} to 1
		set {-td-blk::%g%::12_6} to 1
		set {-td-blk::%g%::12_7} to 1
		set {-td-blk::%g%::15_0} to 1
		set {-td-blk::%g%::15_7} to 1

function TdOpenMap1(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Невидимый фон за экраном — клик в пустое место отвязывает инструмент и закрывает окно 5★
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Верхний HUD (волна, золото, HP, счёт + РАДАР СЛЕДУЮЩЕЙ ВОЛНЫ + режим/кооп)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eТекущая волна"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Личное золото"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cЗдоровье базы"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aОбщий счёт команды"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Радар следующей волны"
		text "&7След: &aСлаймы" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aДолина &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Тактическая рамка + HD карта 352x176 (текстура 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA38BDF8 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_valley.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ БОСС: %value%/%max%" shadow layer 14 hidden

		# Правая панель — Журнал событий (list без скроллбара)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Тактические радар-круги радиуса башен
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Сетка постройки 16x8 (клетка 22x22)
		image "td:textures/gui/tile_build.png" at -221 -85 size 22x22 texture 28x28 anchor center layer 3 id c0_0 run TdCellClick(player, 0, 0) keep open
		image "td:textures/gui/tile_build.png" at -199 -85 size 22x22 texture 28x28 anchor center layer 3 id c1_0 run TdCellClick(player, 1, 0) keep open
		image "td:textures/gui/tile_build.png" at -177 -85 size 22x22 texture 28x28 anchor center layer 3 id c2_0 run TdCellClick(player, 2, 0) keep open
		image "td:textures/gui/tile_build.png" at -155 -85 size 22x22 texture 28x28 anchor center layer 3 id c3_0 run TdCellClick(player, 3, 0) keep open
		image "td:textures/gui/tile_build.png" at -133 -85 size 22x22 texture 28x28 anchor center layer 3 id c4_0 run TdCellClick(player, 4, 0) keep open
		image "td:textures/gui/tile_build.png" at -111 -85 size 22x22 texture 28x28 anchor center layer 3 id c5_0 run TdCellClick(player, 5, 0) keep open
		image "td:textures/gui/tile_build.png" at -89 -85 size 22x22 texture 28x28 anchor center layer 3 id c6_0 run TdCellClick(player, 6, 0) keep open
		image "td:textures/gui/tile_build.png" at -67 -85 size 22x22 texture 28x28 anchor center layer 3 id c7_0 run TdCellClick(player, 7, 0) keep open
		image "td:textures/gui/tile_build.png" at -45 -85 size 22x22 texture 28x28 anchor center layer 3 id c8_0 run TdCellClick(player, 8, 0) keep open
		image "td:textures/gui/tile_build.png" at -23 -85 size 22x22 texture 28x28 anchor center layer 3 id c9_0 run TdCellClick(player, 9, 0) keep open
		image "td:textures/gui/tile_build.png" at -1 -85 size 22x22 texture 28x28 anchor center layer 3 id c10_0 run TdCellClick(player, 10, 0) keep open
		image "td:textures/gui/tile_build.png" at 21 -85 size 22x22 texture 28x28 anchor center layer 3 id c11_0 run TdCellClick(player, 11, 0) keep open
		image "td:textures/gui/tile_build.png" at 43 -85 size 22x22 texture 28x28 anchor center layer 3 id c12_0 run TdCellClick(player, 12, 0) keep open
		image "td:textures/gui/tile_build.png" at 65 -85 size 22x22 texture 28x28 anchor center layer 3 id c13_0 run TdCellClick(player, 13, 0) keep open
		image "td:textures/gui/tile_build.png" at 87 -85 size 22x22 texture 28x28 anchor center layer 3 id c14_0 run TdCellClick(player, 14, 0) keep open
		image "td:textures/gui/tile_build.png" at 109 -85 size 22x22 texture 28x28 anchor center layer 3 id c15_0 run TdCellClick(player, 15, 0) keep open
		image "td:textures/gui/tile_build.png" at 87 -63 size 22x22 texture 28x28 anchor center layer 3 id c14_1 run TdCellClick(player, 14, 1) keep open
		image "td:textures/gui/tile_build.png" at 109 -63 size 22x22 texture 28x28 anchor center layer 3 id c15_1 run TdCellClick(player, 15, 1) keep open
		image "td:textures/gui/tile_build.png" at -221 -41 size 22x22 texture 28x28 anchor center layer 3 id c0_2 run TdCellClick(player, 0, 2) keep open
		image "td:textures/gui/tile_build.png" at -199 -41 size 22x22 texture 28x28 anchor center layer 3 id c1_2 run TdCellClick(player, 1, 2) keep open
		image "td:textures/gui/tile_build.png" at -177 -41 size 22x22 texture 28x28 anchor center layer 3 id c2_2 run TdCellClick(player, 2, 2) keep open
		image "td:textures/gui/tile_build.png" at -155 -41 size 22x22 texture 28x28 anchor center layer 3 id c3_2 run TdCellClick(player, 3, 2) keep open
		image "td:textures/gui/tile_build.png" at -133 -41 size 22x22 texture 28x28 anchor center layer 3 id c4_2 run TdCellClick(player, 4, 2) keep open
		image "td:textures/gui/tile_build.png" at -111 -41 size 22x22 texture 28x28 anchor center layer 3 id c5_2 run TdCellClick(player, 5, 2) keep open
		image "td:textures/gui/tile_build.png" at -89 -41 size 22x22 texture 28x28 anchor center layer 3 id c6_2 run TdCellClick(player, 6, 2) keep open
		image "td:textures/gui/tile_build.png" at -67 -41 size 22x22 texture 28x28 anchor center layer 3 id c7_2 run TdCellClick(player, 7, 2) keep open
		image "td:textures/gui/tile_build.png" at -45 -41 size 22x22 texture 28x28 anchor center layer 3 id c8_2 run TdCellClick(player, 8, 2) keep open
		image "td:textures/gui/tile_build.png" at -23 -41 size 22x22 texture 28x28 anchor center layer 3 id c9_2 run TdCellClick(player, 9, 2) keep open
		image "td:textures/gui/tile_build.png" at -1 -41 size 22x22 texture 28x28 anchor center layer 3 id c10_2 run TdCellClick(player, 10, 2) keep open
		image "td:textures/gui/tile_build.png" at 21 -41 size 22x22 texture 28x28 anchor center layer 3 id c11_2 run TdCellClick(player, 11, 2) keep open
		image "td:textures/gui/tile_build.png" at 43 -41 size 22x22 texture 28x28 anchor center layer 3 id c12_2 run TdCellClick(player, 12, 2) keep open
		image "td:textures/gui/tile_build.png" at 87 -41 size 22x22 texture 28x28 anchor center layer 3 id c14_2 run TdCellClick(player, 14, 2) keep open
		image "td:textures/gui/tile_build.png" at 109 -41 size 22x22 texture 28x28 anchor center layer 3 id c15_2 run TdCellClick(player, 15, 2) keep open
		image "td:textures/gui/tile_build.png" at -221 -19 size 22x22 texture 28x28 anchor center layer 3 id c0_3 run TdCellClick(player, 0, 3) keep open
		image "td:textures/gui/tile_build.png" at -199 -19 size 22x22 texture 28x28 anchor center layer 3 id c1_3 run TdCellClick(player, 1, 3) keep open
		image "td:textures/gui/tile_build.png" at 87 -19 size 22x22 texture 28x28 anchor center layer 3 id c14_3 run TdCellClick(player, 14, 3) keep open
		image "td:textures/gui/tile_build.png" at 109 -19 size 22x22 texture 28x28 anchor center layer 3 id c15_3 run TdCellClick(player, 15, 3) keep open
		image "td:textures/gui/tile_build.png" at -221 3 size 22x22 texture 28x28 anchor center layer 3 id c0_4 run TdCellClick(player, 0, 4) keep open
		image "td:textures/gui/tile_build.png" at -199 3 size 22x22 texture 28x28 anchor center layer 3 id c1_4 run TdCellClick(player, 1, 4) keep open
		image "td:textures/gui/tile_build.png" at -155 3 size 22x22 texture 28x28 anchor center layer 3 id c3_4 run TdCellClick(player, 3, 4) keep open
		image "td:textures/gui/tile_build.png" at -133 3 size 22x22 texture 28x28 anchor center layer 3 id c4_4 run TdCellClick(player, 4, 4) keep open
		image "td:textures/gui/tile_build.png" at -111 3 size 22x22 texture 28x28 anchor center layer 3 id c5_4 run TdCellClick(player, 5, 4) keep open
		image "td:textures/gui/tile_build.png" at -89 3 size 22x22 texture 28x28 anchor center layer 3 id c6_4 run TdCellClick(player, 6, 4) keep open
		image "td:textures/gui/tile_build.png" at -67 3 size 22x22 texture 28x28 anchor center layer 3 id c7_4 run TdCellClick(player, 7, 4) keep open
		image "td:textures/gui/tile_build.png" at -45 3 size 22x22 texture 28x28 anchor center layer 3 id c8_4 run TdCellClick(player, 8, 4) keep open
		image "td:textures/gui/tile_build.png" at -23 3 size 22x22 texture 28x28 anchor center layer 3 id c9_4 run TdCellClick(player, 9, 4) keep open
		image "td:textures/gui/tile_build.png" at -1 3 size 22x22 texture 28x28 anchor center layer 3 id c10_4 run TdCellClick(player, 10, 4) keep open
		image "td:textures/gui/tile_build.png" at 21 3 size 22x22 texture 28x28 anchor center layer 3 id c11_4 run TdCellClick(player, 11, 4) keep open
		image "td:textures/gui/tile_build.png" at 43 3 size 22x22 texture 28x28 anchor center layer 3 id c12_4 run TdCellClick(player, 12, 4) keep open
		image "td:textures/gui/tile_build.png" at 65 3 size 22x22 texture 28x28 anchor center layer 3 id c13_4 run TdCellClick(player, 13, 4) keep open
		image "td:textures/gui/tile_build.png" at 87 3 size 22x22 texture 28x28 anchor center layer 3 id c14_4 run TdCellClick(player, 14, 4) keep open
		image "td:textures/gui/tile_build.png" at 109 3 size 22x22 texture 28x28 anchor center layer 3 id c15_4 run TdCellClick(player, 15, 4) keep open
		image "td:textures/gui/tile_build.png" at -221 25 size 22x22 texture 28x28 anchor center layer 3 id c0_5 run TdCellClick(player, 0, 5) keep open
		image "td:textures/gui/tile_build.png" at -199 25 size 22x22 texture 28x28 anchor center layer 3 id c1_5 run TdCellClick(player, 1, 5) keep open
		image "td:textures/gui/tile_build.png" at -155 25 size 22x22 texture 28x28 anchor center layer 3 id c3_5 run TdCellClick(player, 3, 5) keep open
		image "td:textures/gui/tile_build.png" at -133 25 size 22x22 texture 28x28 anchor center layer 3 id c4_5 run TdCellClick(player, 4, 5) keep open
		image "td:textures/gui/tile_build.png" at -111 25 size 22x22 texture 28x28 anchor center layer 3 id c5_5 run TdCellClick(player, 5, 5) keep open
		image "td:textures/gui/tile_build.png" at -89 25 size 22x22 texture 28x28 anchor center layer 3 id c6_5 run TdCellClick(player, 6, 5) keep open
		image "td:textures/gui/tile_build.png" at -67 25 size 22x22 texture 28x28 anchor center layer 3 id c7_5 run TdCellClick(player, 7, 5) keep open
		image "td:textures/gui/tile_build.png" at -45 25 size 22x22 texture 28x28 anchor center layer 3 id c8_5 run TdCellClick(player, 8, 5) keep open
		image "td:textures/gui/tile_build.png" at -23 25 size 22x22 texture 28x28 anchor center layer 3 id c9_5 run TdCellClick(player, 9, 5) keep open
		image "td:textures/gui/tile_build.png" at -1 25 size 22x22 texture 28x28 anchor center layer 3 id c10_5 run TdCellClick(player, 10, 5) keep open
		image "td:textures/gui/tile_build.png" at 21 25 size 22x22 texture 28x28 anchor center layer 3 id c11_5 run TdCellClick(player, 11, 5) keep open
		image "td:textures/gui/tile_build.png" at 43 25 size 22x22 texture 28x28 anchor center layer 3 id c12_5 run TdCellClick(player, 12, 5) keep open
		image "td:textures/gui/tile_build.png" at 65 25 size 22x22 texture 28x28 anchor center layer 3 id c13_5 run TdCellClick(player, 13, 5) keep open
		image "td:textures/gui/tile_build.png" at 87 25 size 22x22 texture 28x28 anchor center layer 3 id c14_5 run TdCellClick(player, 14, 5) keep open
		image "td:textures/gui/tile_build.png" at 109 25 size 22x22 texture 28x28 anchor center layer 3 id c15_5 run TdCellClick(player, 15, 5) keep open
		image "td:textures/gui/tile_build.png" at -221 47 size 22x22 texture 28x28 anchor center layer 3 id c0_6 run TdCellClick(player, 0, 6) keep open
		image "td:textures/gui/tile_build.png" at -199 47 size 22x22 texture 28x28 anchor center layer 3 id c1_6 run TdCellClick(player, 1, 6) keep open
		image "td:textures/gui/tile_build.png" at -221 69 size 22x22 texture 28x28 anchor center layer 3 id c0_7 run TdCellClick(player, 0, 7) keep open
		image "td:textures/gui/tile_build.png" at -199 69 size 22x22 texture 28x28 anchor center layer 3 id c1_7 run TdCellClick(player, 1, 7) keep open
		image "td:textures/gui/tile_build.png" at -177 69 size 22x22 texture 28x28 anchor center layer 3 id c2_7 run TdCellClick(player, 2, 7) keep open
		image "td:textures/gui/tile_build.png" at -155 69 size 22x22 texture 28x28 anchor center layer 3 id c3_7 run TdCellClick(player, 3, 7) keep open
		image "td:textures/gui/tile_build.png" at -133 69 size 22x22 texture 28x28 anchor center layer 3 id c4_7 run TdCellClick(player, 4, 7) keep open
		image "td:textures/gui/tile_build.png" at -111 69 size 22x22 texture 28x28 anchor center layer 3 id c5_7 run TdCellClick(player, 5, 7) keep open
		image "td:textures/gui/tile_build.png" at -89 69 size 22x22 texture 28x28 anchor center layer 3 id c6_7 run TdCellClick(player, 6, 7) keep open
		image "td:textures/gui/tile_build.png" at -67 69 size 22x22 texture 28x28 anchor center layer 3 id c7_7 run TdCellClick(player, 7, 7) keep open
		image "td:textures/gui/tile_build.png" at -45 69 size 22x22 texture 28x28 anchor center layer 3 id c8_7 run TdCellClick(player, 8, 7) keep open
		image "td:textures/gui/tile_build.png" at -23 69 size 22x22 texture 28x28 anchor center layer 3 id c9_7 run TdCellClick(player, 9, 7) keep open
		image "td:textures/gui/tile_build.png" at -1 69 size 22x22 texture 28x28 anchor center layer 3 id c10_7 run TdCellClick(player, 10, 7) keep open
		image "td:textures/gui/tile_build.png" at 21 69 size 22x22 texture 28x28 anchor center layer 3 id c11_7 run TdCellClick(player, 11, 7) keep open
		image "td:textures/gui/tile_build.png" at 43 69 size 22x22 texture 28x28 anchor center layer 3 id c12_7 run TdCellClick(player, 12, 7) keep open
		image "td:textures/gui/tile_build.png" at 65 69 size 22x22 texture 28x28 anchor center layer 3 id c13_7 run TdCellClick(player, 13, 7) keep open
		image "td:textures/gui/tile_build.png" at 87 69 size 22x22 texture 28x28 anchor center layer 3 id c14_7 run TdCellClick(player, 14, 7) keep open
		image "td:textures/gui/tile_build.png" at 109 69 size 22x22 texture 28x28 anchor center layer 3 id c15_7 run TdCellClick(player, 15, 7) keep open

		# Пул звёзд уровней и специализаций 5А/5Б (до 32 башен)
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st1 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st2 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st3 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st4 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st5 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st6 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st7 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st8 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st9 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st10 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st11 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st12 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st13 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st14 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st15 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st16 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st17 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st18 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st19 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st20 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st21 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st22 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st23 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st24 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st25 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st26 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st27 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st28 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st29 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st30 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st31 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st32 hidden

		# 11 слотов обычных врагов + 1 слот Босса + тонкие HP-бары
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e1 hidden
		bar "ehp1" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e2 hidden
		bar "ehp2" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e3 hidden
		bar "ehp3" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e4 hidden
		bar "ehp4" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e5 hidden
		bar "ehp5" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e6 hidden
		bar "ehp6" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e7 hidden
		bar "ehp7" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e8 hidden
		bar "ehp8" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e9 hidden
		bar "ehp9" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e10 hidden
		bar "ehp10" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -63 size 20x20 texture 64x64 anchor center layer 7 id e11 hidden
		bar "ehp11" value 100 max 100 at -221 -74 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_boss.png" at -221 -63 size 28x28 texture 64x64 anchor center layer 8 id e12 hidden
		bar "ehp12" value 100 max 100 at -221 -79 size 26x4 anchor center color #FFEF4444 background #CC1A0A0A layer 9 hidden

		# 6 летающих HD прожектайлов
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# Модальное окно выбора специализации ✦5★ (Путь А или Путь Б) на 4-м уровне башни!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ ВЫБОР ЭВОЛЮЦИИ 5★ (570з) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Путь А" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Описание А" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Ветка А (570з)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Путь Б" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Описание Б" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Ветка Б (570з)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Отмена" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Строка статуса + Оверлей победы/поражения + кнопка Бесконечного режима!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&e[1] Баллиста &7— ЛКМ строить/улучшать | &b[T] Цель башни &7| &64★→5★ Выбор ветки А/Б!" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lБАЗА ПАЛА!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fНажми &eR &f(рестарт) или &eM &f(меню)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dПродолжить этот же матч дальше по волнам 1..∞%nl%&7со всеми вашими башнями для рекорда в Топе!"

		# Нижняя панель: 9 HD башен + Приоритет цели [T], Продать [X], Авто, Курсор, Рестарт, Меню
		box at 0 121 size 468x40 anchor center color #EE090E1A gradient #EE111827 border #FF1E293B radius 6 shadow blur layer 11
		box at -218 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -186 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -154 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -122 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -90 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -58 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -26 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 6 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 38 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -218 106 size 26x2 anchor center color #FFFACC15 radius 1 id sel_bar hidden layer 13
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Эльфийская Баллиста &650з%nl%&8▪ &7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальн: &b78%nl%&6✦ 5А Шквал: &f2 цели сразу%nl%&b✦ 5Б Пронзатель: &fпробивает щит/уворот + урон быстрым"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Мортира «Вулкан» &695з%nl%&8▪ &7Урон: &f36 &c(Сплеш) &8| &7Дальн: &b74%nl%&6✦ 5А Напалм: &fмега-сплеш + мощный ожог%nl%&b✦ 5Б Кластер: &fx1.45 урона + контузия (стан)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Крио-Обелиск &685з%nl%&8▪ &7Аура: &f8 ур. &b(40% замедл. в радиусе 76)%nl%&6✦ 5А Стужа: &f55% замедл. + 18% заморозка%nl%&b✦ 5Б Хрупкий Лёд: &fвраги получают +30% урона от всех!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Аркан-Шпиль &6130з%nl%&8▪ &7Урон: &f32 &8| &7Дальн: &b106%nl%&6✦ 5А Убийца Боссов: &fx2.2 Боссам + 5% макс.HP%nl%&b✦ 5Б Сингулярность: &fсплеш + отброс мобов назад!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Плазмо-Тесла &6115з%nl%&8▪ &7Урон: &f20 &b(Цепь на 3 цели) &8| &7Дальн: &b86%nl%&6✦ 5А Цепной Шторм: &f6 целей + микро-стан%nl%&b✦ 5Б Сверхпроводник: &fx1.8 урон + сжигает щит и реген!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Рейлган «Сокол» &6150з%nl%&8▪ &7Урон: &f56 &c(Крит 25%) &8| &7Дальн: &b172%nl%&6✦ 5А Палач: &fкрит 45% x2.5 + Казнь <22% HP%nl%&b✦ 5Б Гаусс-Калибр: &f+35 дальн., x2.05 пробивной урон"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Чумной Реактор &6105з%nl%&8▪ &7Урон: &f12 + &aКислота (DOT) &8| &7Дальн: &b80%nl%&6✦ 5А Пандемия: &fзаражает всех врагов вокруг%nl%&b✦ 5Б Био-Взрыв: &fx1.5 яд + взрыв туши при смерти!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Монетный Двор &6140з%nl%&8▪ &7Доход: &6+28/+50/+80/+120з &7за волну%nl%&6✦ 5А Золотой Дворец: &f+185з и +1 HP базе%nl%&b✦ 5Б Центробанк: &f+130з + 12% вклада (до +290з!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] Боевой Маяк (Баффер) &6125з%nl%&8▪ &7Бафф-аура: &d+18..42% урона &7башням в радиусе 68%nl%&6✦ 5А Знамя Империи: &f+55% урон, ускор. стрельбы и +25з%nl%&b✦ 5Б Радар Наведения: &f+38% урон, +22% дальн., меткость!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aСтарт/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aСтарт волны / Скорость x1↔x2 &8[Space]"
		toggle "Авто" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aАвто-старт волн"
		toggle "Курсор" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bИконка выбранной башни у курсора &8[C]"
		button "&bЦель" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bРежим смены приоритета цели &8[T]%nl%&7Первый → Макс.HP → Слабый → Быстрый%nl%&8(На башне 5★ также работает прямой ЛКМ!)"
		button "&cПродать" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cПродать башню за 70% &8[X]"
		button "Заново" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eРестарт карты &8[R]"
		button "Меню" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eВыбор карты, Топ и База знаний &8[M]"

		# Привязанная к курсору иконка текущего инструмента
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap2(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Невидимый фон за экраном — клик в пустое место отвязывает инструмент и закрывает окно 5★
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Верхний HUD (волна, золото, HP, счёт + РАДАР СЛЕДУЮЩЕЙ ВОЛНЫ + режим/кооп)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eТекущая волна"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Личное золото"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cЗдоровье базы"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aОбщий счёт команды"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Радар следующей волны"
		text "&7След: &aСлаймы" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aДолина &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Тактическая рамка + HD карта 352x176 (текстура 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AAF97316 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_volcano.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ БОСС: %value%/%max%" shadow layer 14 hidden

		# Правая панель — Журнал событий (list без скроллбара)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Тактические радар-круги радиуса башен
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Сетка постройки 16x8 (клетка 22x22)
		image "td:textures/gui/tile_build.png" at -111 -85 size 22x22 texture 28x28 anchor center layer 3 id c5_0 run TdCellClick(player, 5, 0) keep open
		image "td:textures/gui/tile_build.png" at -89 -85 size 22x22 texture 28x28 anchor center layer 3 id c6_0 run TdCellClick(player, 6, 0) keep open
		image "td:textures/gui/tile_build.png" at -67 -85 size 22x22 texture 28x28 anchor center layer 3 id c7_0 run TdCellClick(player, 7, 0) keep open
		image "td:textures/gui/tile_build.png" at -45 -85 size 22x22 texture 28x28 anchor center layer 3 id c8_0 run TdCellClick(player, 8, 0) keep open
		image "td:textures/gui/tile_build.png" at -23 -85 size 22x22 texture 28x28 anchor center layer 3 id c9_0 run TdCellClick(player, 9, 0) keep open
		image "td:textures/gui/tile_build.png" at -1 -85 size 22x22 texture 28x28 anchor center layer 3 id c10_0 run TdCellClick(player, 10, 0) keep open
		image "td:textures/gui/tile_build.png" at 21 -85 size 22x22 texture 28x28 anchor center layer 3 id c11_0 run TdCellClick(player, 11, 0) keep open
		image "td:textures/gui/tile_build.png" at 43 -85 size 22x22 texture 28x28 anchor center layer 3 id c12_0 run TdCellClick(player, 12, 0) keep open
		image "td:textures/gui/tile_build.png" at 65 -85 size 22x22 texture 28x28 anchor center layer 3 id c13_0 run TdCellClick(player, 13, 0) keep open
		image "td:textures/gui/tile_build.png" at 87 -85 size 22x22 texture 28x28 anchor center layer 3 id c14_0 run TdCellClick(player, 14, 0) keep open
		image "td:textures/gui/tile_build.png" at 109 -85 size 22x22 texture 28x28 anchor center layer 3 id c15_0 run TdCellClick(player, 15, 0) keep open
		image "td:textures/gui/tile_build.png" at -221 -63 size 22x22 texture 28x28 anchor center layer 3 id c0_1 run TdCellClick(player, 0, 1) keep open
		image "td:textures/gui/tile_build.png" at -199 -63 size 22x22 texture 28x28 anchor center layer 3 id c1_1 run TdCellClick(player, 1, 1) keep open
		image "td:textures/gui/tile_build.png" at -177 -63 size 22x22 texture 28x28 anchor center layer 3 id c2_1 run TdCellClick(player, 2, 1) keep open
		image "td:textures/gui/tile_build.png" at -155 -63 size 22x22 texture 28x28 anchor center layer 3 id c3_1 run TdCellClick(player, 3, 1) keep open
		image "td:textures/gui/tile_build.png" at -111 -63 size 22x22 texture 28x28 anchor center layer 3 id c5_1 run TdCellClick(player, 5, 1) keep open
		image "td:textures/gui/tile_build.png" at -89 -63 size 22x22 texture 28x28 anchor center layer 3 id c6_1 run TdCellClick(player, 6, 1) keep open
		image "td:textures/gui/tile_build.png" at -67 -63 size 22x22 texture 28x28 anchor center layer 3 id c7_1 run TdCellClick(player, 7, 1) keep open
		image "td:textures/gui/tile_build.png" at -45 -63 size 22x22 texture 28x28 anchor center layer 3 id c8_1 run TdCellClick(player, 8, 1) keep open
		image "td:textures/gui/tile_build.png" at 87 -63 size 22x22 texture 28x28 anchor center layer 3 id c14_1 run TdCellClick(player, 14, 1) keep open
		image "td:textures/gui/tile_build.png" at 109 -63 size 22x22 texture 28x28 anchor center layer 3 id c15_1 run TdCellClick(player, 15, 1) keep open
		image "td:textures/gui/tile_build.png" at -221 -41 size 22x22 texture 28x28 anchor center layer 3 id c0_2 run TdCellClick(player, 0, 2) keep open
		image "td:textures/gui/tile_build.png" at -199 -41 size 22x22 texture 28x28 anchor center layer 3 id c1_2 run TdCellClick(player, 1, 2) keep open
		image "td:textures/gui/tile_build.png" at -177 -41 size 22x22 texture 28x28 anchor center layer 3 id c2_2 run TdCellClick(player, 2, 2) keep open
		image "td:textures/gui/tile_build.png" at -155 -41 size 22x22 texture 28x28 anchor center layer 3 id c3_2 run TdCellClick(player, 3, 2) keep open
		image "td:textures/gui/tile_build.png" at -111 -41 size 22x22 texture 28x28 anchor center layer 3 id c5_2 run TdCellClick(player, 5, 2) keep open
		image "td:textures/gui/tile_build.png" at -89 -41 size 22x22 texture 28x28 anchor center layer 3 id c6_2 run TdCellClick(player, 6, 2) keep open
		image "td:textures/gui/tile_build.png" at -67 -41 size 22x22 texture 28x28 anchor center layer 3 id c7_2 run TdCellClick(player, 7, 2) keep open
		image "td:textures/gui/tile_build.png" at -45 -41 size 22x22 texture 28x28 anchor center layer 3 id c8_2 run TdCellClick(player, 8, 2) keep open
		image "td:textures/gui/tile_build.png" at -1 -41 size 22x22 texture 28x28 anchor center layer 3 id c10_2 run TdCellClick(player, 10, 2) keep open
		image "td:textures/gui/tile_build.png" at 21 -41 size 22x22 texture 28x28 anchor center layer 3 id c11_2 run TdCellClick(player, 11, 2) keep open
		image "td:textures/gui/tile_build.png" at 43 -41 size 22x22 texture 28x28 anchor center layer 3 id c12_2 run TdCellClick(player, 12, 2) keep open
		image "td:textures/gui/tile_build.png" at 87 -41 size 22x22 texture 28x28 anchor center layer 3 id c14_2 run TdCellClick(player, 14, 2) keep open
		image "td:textures/gui/tile_build.png" at 109 -41 size 22x22 texture 28x28 anchor center layer 3 id c15_2 run TdCellClick(player, 15, 2) keep open
		image "td:textures/gui/tile_build.png" at -221 -19 size 22x22 texture 28x28 anchor center layer 3 id c0_3 run TdCellClick(player, 0, 3) keep open
		image "td:textures/gui/tile_build.png" at -199 -19 size 22x22 texture 28x28 anchor center layer 3 id c1_3 run TdCellClick(player, 1, 3) keep open
		image "td:textures/gui/tile_build.png" at -177 -19 size 22x22 texture 28x28 anchor center layer 3 id c2_3 run TdCellClick(player, 2, 3) keep open
		image "td:textures/gui/tile_build.png" at -155 -19 size 22x22 texture 28x28 anchor center layer 3 id c3_3 run TdCellClick(player, 3, 3) keep open
		image "td:textures/gui/tile_build.png" at -111 -19 size 22x22 texture 28x28 anchor center layer 3 id c5_3 run TdCellClick(player, 5, 3) keep open
		image "td:textures/gui/tile_build.png" at -89 -19 size 22x22 texture 28x28 anchor center layer 3 id c6_3 run TdCellClick(player, 6, 3) keep open
		image "td:textures/gui/tile_build.png" at -67 -19 size 22x22 texture 28x28 anchor center layer 3 id c7_3 run TdCellClick(player, 7, 3) keep open
		image "td:textures/gui/tile_build.png" at -45 -19 size 22x22 texture 28x28 anchor center layer 3 id c8_3 run TdCellClick(player, 8, 3) keep open
		image "td:textures/gui/tile_build.png" at -1 -19 size 22x22 texture 28x28 anchor center layer 3 id c10_3 run TdCellClick(player, 10, 3) keep open
		image "td:textures/gui/tile_build.png" at 21 -19 size 22x22 texture 28x28 anchor center layer 3 id c11_3 run TdCellClick(player, 11, 3) keep open
		image "td:textures/gui/tile_build.png" at 43 -19 size 22x22 texture 28x28 anchor center layer 3 id c12_3 run TdCellClick(player, 12, 3) keep open
		image "td:textures/gui/tile_build.png" at 87 -19 size 22x22 texture 28x28 anchor center layer 3 id c14_3 run TdCellClick(player, 14, 3) keep open
		image "td:textures/gui/tile_build.png" at 109 -19 size 22x22 texture 28x28 anchor center layer 3 id c15_3 run TdCellClick(player, 15, 3) keep open
		image "td:textures/gui/tile_build.png" at -221 3 size 22x22 texture 28x28 anchor center layer 3 id c0_4 run TdCellClick(player, 0, 4) keep open
		image "td:textures/gui/tile_build.png" at -199 3 size 22x22 texture 28x28 anchor center layer 3 id c1_4 run TdCellClick(player, 1, 4) keep open
		image "td:textures/gui/tile_build.png" at -177 3 size 22x22 texture 28x28 anchor center layer 3 id c2_4 run TdCellClick(player, 2, 4) keep open
		image "td:textures/gui/tile_build.png" at -155 3 size 22x22 texture 28x28 anchor center layer 3 id c3_4 run TdCellClick(player, 3, 4) keep open
		image "td:textures/gui/tile_build.png" at -111 3 size 22x22 texture 28x28 anchor center layer 3 id c5_4 run TdCellClick(player, 5, 4) keep open
		image "td:textures/gui/tile_build.png" at -89 3 size 22x22 texture 28x28 anchor center layer 3 id c6_4 run TdCellClick(player, 6, 4) keep open
		image "td:textures/gui/tile_build.png" at -67 3 size 22x22 texture 28x28 anchor center layer 3 id c7_4 run TdCellClick(player, 7, 4) keep open
		image "td:textures/gui/tile_build.png" at -45 3 size 22x22 texture 28x28 anchor center layer 3 id c8_4 run TdCellClick(player, 8, 4) keep open
		image "td:textures/gui/tile_build.png" at -1 3 size 22x22 texture 28x28 anchor center layer 3 id c10_4 run TdCellClick(player, 10, 4) keep open
		image "td:textures/gui/tile_build.png" at 21 3 size 22x22 texture 28x28 anchor center layer 3 id c11_4 run TdCellClick(player, 11, 4) keep open
		image "td:textures/gui/tile_build.png" at 43 3 size 22x22 texture 28x28 anchor center layer 3 id c12_4 run TdCellClick(player, 12, 4) keep open
		image "td:textures/gui/tile_build.png" at 87 3 size 22x22 texture 28x28 anchor center layer 3 id c14_4 run TdCellClick(player, 14, 4) keep open
		image "td:textures/gui/tile_build.png" at 109 3 size 22x22 texture 28x28 anchor center layer 3 id c15_4 run TdCellClick(player, 15, 4) keep open
		image "td:textures/gui/tile_build.png" at -221 25 size 22x22 texture 28x28 anchor center layer 3 id c0_5 run TdCellClick(player, 0, 5) keep open
		image "td:textures/gui/tile_build.png" at -199 25 size 22x22 texture 28x28 anchor center layer 3 id c1_5 run TdCellClick(player, 1, 5) keep open
		image "td:textures/gui/tile_build.png" at -177 25 size 22x22 texture 28x28 anchor center layer 3 id c2_5 run TdCellClick(player, 2, 5) keep open
		image "td:textures/gui/tile_build.png" at -155 25 size 22x22 texture 28x28 anchor center layer 3 id c3_5 run TdCellClick(player, 3, 5) keep open
		image "td:textures/gui/tile_build.png" at -111 25 size 22x22 texture 28x28 anchor center layer 3 id c5_5 run TdCellClick(player, 5, 5) keep open
		image "td:textures/gui/tile_build.png" at -89 25 size 22x22 texture 28x28 anchor center layer 3 id c6_5 run TdCellClick(player, 6, 5) keep open
		image "td:textures/gui/tile_build.png" at -67 25 size 22x22 texture 28x28 anchor center layer 3 id c7_5 run TdCellClick(player, 7, 5) keep open
		image "td:textures/gui/tile_build.png" at -45 25 size 22x22 texture 28x28 anchor center layer 3 id c8_5 run TdCellClick(player, 8, 5) keep open
		image "td:textures/gui/tile_build.png" at -1 25 size 22x22 texture 28x28 anchor center layer 3 id c10_5 run TdCellClick(player, 10, 5) keep open
		image "td:textures/gui/tile_build.png" at 21 25 size 22x22 texture 28x28 anchor center layer 3 id c11_5 run TdCellClick(player, 11, 5) keep open
		image "td:textures/gui/tile_build.png" at 43 25 size 22x22 texture 28x28 anchor center layer 3 id c12_5 run TdCellClick(player, 12, 5) keep open
		image "td:textures/gui/tile_build.png" at -221 47 size 22x22 texture 28x28 anchor center layer 3 id c0_6 run TdCellClick(player, 0, 6) keep open
		image "td:textures/gui/tile_build.png" at -199 47 size 22x22 texture 28x28 anchor center layer 3 id c1_6 run TdCellClick(player, 1, 6) keep open
		image "td:textures/gui/tile_build.png" at -177 47 size 22x22 texture 28x28 anchor center layer 3 id c2_6 run TdCellClick(player, 2, 6) keep open
		image "td:textures/gui/tile_build.png" at -155 47 size 22x22 texture 28x28 anchor center layer 3 id c3_6 run TdCellClick(player, 3, 6) keep open
		image "td:textures/gui/tile_build.png" at -1 47 size 22x22 texture 28x28 anchor center layer 3 id c10_6 run TdCellClick(player, 10, 6) keep open
		image "td:textures/gui/tile_build.png" at 21 47 size 22x22 texture 28x28 anchor center layer 3 id c11_6 run TdCellClick(player, 11, 6) keep open
		image "td:textures/gui/tile_build.png" at 43 47 size 22x22 texture 28x28 anchor center layer 3 id c12_6 run TdCellClick(player, 12, 6) keep open
		image "td:textures/gui/tile_build.png" at 65 47 size 22x22 texture 28x28 anchor center layer 3 id c13_6 run TdCellClick(player, 13, 6) keep open
		image "td:textures/gui/tile_build.png" at 87 47 size 22x22 texture 28x28 anchor center layer 3 id c14_6 run TdCellClick(player, 14, 6) keep open
		image "td:textures/gui/tile_build.png" at 109 47 size 22x22 texture 28x28 anchor center layer 3 id c15_6 run TdCellClick(player, 15, 6) keep open
		image "td:textures/gui/tile_build.png" at -221 69 size 22x22 texture 28x28 anchor center layer 3 id c0_7 run TdCellClick(player, 0, 7) keep open
		image "td:textures/gui/tile_build.png" at -199 69 size 22x22 texture 28x28 anchor center layer 3 id c1_7 run TdCellClick(player, 1, 7) keep open
		image "td:textures/gui/tile_build.png" at -177 69 size 22x22 texture 28x28 anchor center layer 3 id c2_7 run TdCellClick(player, 2, 7) keep open
		image "td:textures/gui/tile_build.png" at -155 69 size 22x22 texture 28x28 anchor center layer 3 id c3_7 run TdCellClick(player, 3, 7) keep open
		image "td:textures/gui/tile_build.png" at -133 69 size 22x22 texture 28x28 anchor center layer 3 id c4_7 run TdCellClick(player, 4, 7) keep open
		image "td:textures/gui/tile_build.png" at -111 69 size 22x22 texture 28x28 anchor center layer 3 id c5_7 run TdCellClick(player, 5, 7) keep open
		image "td:textures/gui/tile_build.png" at -89 69 size 22x22 texture 28x28 anchor center layer 3 id c6_7 run TdCellClick(player, 6, 7) keep open
		image "td:textures/gui/tile_build.png" at -67 69 size 22x22 texture 28x28 anchor center layer 3 id c7_7 run TdCellClick(player, 7, 7) keep open
		image "td:textures/gui/tile_build.png" at -45 69 size 22x22 texture 28x28 anchor center layer 3 id c8_7 run TdCellClick(player, 8, 7) keep open
		image "td:textures/gui/tile_build.png" at -23 69 size 22x22 texture 28x28 anchor center layer 3 id c9_7 run TdCellClick(player, 9, 7) keep open
		image "td:textures/gui/tile_build.png" at -1 69 size 22x22 texture 28x28 anchor center layer 3 id c10_7 run TdCellClick(player, 10, 7) keep open
		image "td:textures/gui/tile_build.png" at 21 69 size 22x22 texture 28x28 anchor center layer 3 id c11_7 run TdCellClick(player, 11, 7) keep open
		image "td:textures/gui/tile_build.png" at 43 69 size 22x22 texture 28x28 anchor center layer 3 id c12_7 run TdCellClick(player, 12, 7) keep open
		image "td:textures/gui/tile_build.png" at 65 69 size 22x22 texture 28x28 anchor center layer 3 id c13_7 run TdCellClick(player, 13, 7) keep open
		image "td:textures/gui/tile_build.png" at 87 69 size 22x22 texture 28x28 anchor center layer 3 id c14_7 run TdCellClick(player, 14, 7) keep open
		image "td:textures/gui/tile_build.png" at 109 69 size 22x22 texture 28x28 anchor center layer 3 id c15_7 run TdCellClick(player, 15, 7) keep open

		# Пул звёзд уровней и специализаций 5А/5Б (до 32 башен)
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st1 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st2 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st3 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st4 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st5 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st6 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st7 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st8 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st9 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st10 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st11 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st12 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st13 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st14 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st15 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st16 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st17 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st18 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st19 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st20 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st21 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st22 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st23 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st24 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st25 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st26 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st27 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st28 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st29 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st30 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st31 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st32 hidden

		# 11 слотов обычных врагов + 1 слот Босса + тонкие HP-бары
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e1 hidden
		bar "ehp1" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e2 hidden
		bar "ehp2" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e3 hidden
		bar "ehp3" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e4 hidden
		bar "ehp4" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e5 hidden
		bar "ehp5" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e6 hidden
		bar "ehp6" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e7 hidden
		bar "ehp7" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e8 hidden
		bar "ehp8" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e9 hidden
		bar "ehp9" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e10 hidden
		bar "ehp10" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -85 size 20x20 texture 64x64 anchor center layer 7 id e11 hidden
		bar "ehp11" value 100 max 100 at -221 -96 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_boss.png" at -221 -85 size 28x28 texture 64x64 anchor center layer 8 id e12 hidden
		bar "ehp12" value 100 max 100 at -221 -101 size 26x4 anchor center color #FFEF4444 background #CC1A0A0A layer 9 hidden

		# 6 летающих HD прожектайлов
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# Модальное окно выбора специализации ✦5★ (Путь А или Путь Б) на 4-м уровне башни!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ ВЫБОР ЭВОЛЮЦИИ 5★ (570з) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Путь А" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Описание А" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Ветка А (570з)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Путь Б" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Описание Б" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Ветка Б (570з)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Отмена" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Строка статуса + Оверлей победы/поражения + кнопка Бесконечного режима!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&6Лавовый каньон: &f+10% урон башен | &b[T] Приоритет целей &7| &64★→5★ Ветки А/Б" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lБАЗА ПАЛА!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fНажми &eR &f(рестарт) или &eM &f(меню)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dПродолжить этот же матч дальше по волнам 1..∞%nl%&7со всеми вашими башнями для рекорда в Топе!"

		# Нижняя панель: 9 HD башен + Приоритет цели [T], Продать [X], Авто, Курсор, Рестарт, Меню
		box at 0 121 size 468x40 anchor center color #EE090E1A gradient #EE111827 border #FF1E293B radius 6 shadow blur layer 11
		box at -218 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -186 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -154 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -122 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -90 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -58 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -26 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 6 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 38 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -218 106 size 26x2 anchor center color #FFFACC15 radius 1 id sel_bar hidden layer 13
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Эльфийская Баллиста &650з%nl%&8▪ &7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальн: &b78%nl%&6✦ 5А Шквал: &f2 цели сразу%nl%&b✦ 5Б Пронзатель: &fпробивает щит/уворот + урон быстрым"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Мортира «Вулкан» &695з%nl%&8▪ &7Урон: &f36 &c(Сплеш) &8| &7Дальн: &b74%nl%&6✦ 5А Напалм: &fмега-сплеш + мощный ожог%nl%&b✦ 5Б Кластер: &fx1.45 урона + контузия (стан)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Крио-Обелиск &685з%nl%&8▪ &7Аура: &f8 ур. &b(40% замедл. в радиусе 76)%nl%&6✦ 5А Стужа: &f55% замедл. + 18% заморозка%nl%&b✦ 5Б Хрупкий Лёд: &fвраги получают +30% урона от всех!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Аркан-Шпиль &6130з%nl%&8▪ &7Урон: &f32 &8| &7Дальн: &b106%nl%&6✦ 5А Убийца Боссов: &fx2.2 Боссам + 5% макс.HP%nl%&b✦ 5Б Сингулярность: &fсплеш + отброс мобов назад!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Плазмо-Тесла &6115з%nl%&8▪ &7Урон: &f20 &b(Цепь на 3 цели) &8| &7Дальн: &b86%nl%&6✦ 5А Цепной Шторм: &f6 целей + микро-стан%nl%&b✦ 5Б Сверхпроводник: &fx1.8 урон + сжигает щит и реген!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Рейлган «Сокол» &6150з%nl%&8▪ &7Урон: &f56 &c(Крит 25%) &8| &7Дальн: &b172%nl%&6✦ 5А Палач: &fкрит 45% x2.5 + Казнь <22% HP%nl%&b✦ 5Б Гаусс-Калибр: &f+35 дальн., x2.05 пробивной урон"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Чумной Реактор &6105з%nl%&8▪ &7Урон: &f12 + &aКислота (DOT) &8| &7Дальн: &b80%nl%&6✦ 5А Пандемия: &fзаражает всех врагов вокруг%nl%&b✦ 5Б Био-Взрыв: &fx1.5 яд + взрыв туши при смерти!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Монетный Двор &6140з%nl%&8▪ &7Доход: &6+28/+50/+80/+120з &7за волну%nl%&6✦ 5А Золотой Дворец: &f+185з и +1 HP базе%nl%&b✦ 5Б Центробанк: &f+130з + 12% вклада (до +290з!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] Боевой Маяк (Баффер) &6125з%nl%&8▪ &7Бафф-аура: &d+18..42% урона &7башням в радиусе 68%nl%&6✦ 5А Знамя Империи: &f+55% урон, ускор. стрельбы и +25з%nl%&b✦ 5Б Радар Наведения: &f+38% урон, +22% дальн., меткость!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aСтарт/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aСтарт волны / Скорость x1↔x2 &8[Space]"
		toggle "Авто" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aАвто-старт волн"
		toggle "Курсор" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bИконка выбранной башни у курсора &8[C]"
		button "&bЦель" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bРежим смены приоритета цели &8[T]%nl%&7Первый → Макс.HP → Слабый → Быстрый%nl%&8(На башне 5★ также работает прямой ЛКМ!)"
		button "&cПродать" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cПродать башню за 70% &8[X]"
		button "Заново" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eРестарт карты &8[R]"
		button "Меню" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eВыбор карты, Топ и База знаний &8[M]"

		# Привязанная к курсору иконка текущего инструмента
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap3(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Невидимый фон за экраном — клик в пустое место отвязывает инструмент и закрывает окно 5★
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Верхний HUD (волна, золото, HP, счёт + РАДАР СЛЕДУЮЩЕЙ ВОЛНЫ + режим/кооп)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eТекущая волна"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Личное золото"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cЗдоровье базы"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aОбщий счёт команды"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Радар следующей волны"
		text "&7След: &aСлаймы" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aДолина &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Тактическая рамка + HD карта 352x176 (текстура 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA38BDF8 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_ice.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ БОСС: %value%/%max%" shadow layer 14 hidden

		# Правая панель — Журнал событий (list без скроллбара)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Тактические радар-круги радиуса башен
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Сетка постройки 16x8 (клетка 22x22)
		image "td:textures/gui/tile_build.png" at -221 -85 size 22x22 texture 28x28 anchor center layer 3 id c0_0 run TdCellClick(player, 0, 0) keep open
		image "td:textures/gui/tile_build.png" at -199 -85 size 22x22 texture 28x28 anchor center layer 3 id c1_0 run TdCellClick(player, 1, 0) keep open
		image "td:textures/gui/tile_build.png" at -177 -85 size 22x22 texture 28x28 anchor center layer 3 id c2_0 run TdCellClick(player, 2, 0) keep open
		image "td:textures/gui/tile_build.png" at -155 -85 size 22x22 texture 28x28 anchor center layer 3 id c3_0 run TdCellClick(player, 3, 0) keep open
		image "td:textures/gui/tile_build.png" at -133 -85 size 22x22 texture 28x28 anchor center layer 3 id c4_0 run TdCellClick(player, 4, 0) keep open
		image "td:textures/gui/tile_build.png" at -111 -85 size 22x22 texture 28x28 anchor center layer 3 id c5_0 run TdCellClick(player, 5, 0) keep open
		image "td:textures/gui/tile_build.png" at -89 -85 size 22x22 texture 28x28 anchor center layer 3 id c6_0 run TdCellClick(player, 6, 0) keep open
		image "td:textures/gui/tile_build.png" at -67 -85 size 22x22 texture 28x28 anchor center layer 3 id c7_0 run TdCellClick(player, 7, 0) keep open
		image "td:textures/gui/tile_build.png" at -45 -85 size 22x22 texture 28x28 anchor center layer 3 id c8_0 run TdCellClick(player, 8, 0) keep open
		image "td:textures/gui/tile_build.png" at -23 -85 size 22x22 texture 28x28 anchor center layer 3 id c9_0 run TdCellClick(player, 9, 0) keep open
		image "td:textures/gui/tile_build.png" at -1 -85 size 22x22 texture 28x28 anchor center layer 3 id c10_0 run TdCellClick(player, 10, 0) keep open
		image "td:textures/gui/tile_build.png" at 21 -85 size 22x22 texture 28x28 anchor center layer 3 id c11_0 run TdCellClick(player, 11, 0) keep open
		image "td:textures/gui/tile_build.png" at 43 -85 size 22x22 texture 28x28 anchor center layer 3 id c12_0 run TdCellClick(player, 12, 0) keep open
		image "td:textures/gui/tile_build.png" at 65 -85 size 22x22 texture 28x28 anchor center layer 3 id c13_0 run TdCellClick(player, 13, 0) keep open
		image "td:textures/gui/tile_build.png" at 87 -85 size 22x22 texture 28x28 anchor center layer 3 id c14_0 run TdCellClick(player, 14, 0) keep open
		image "td:textures/gui/tile_build.png" at 109 -85 size 22x22 texture 28x28 anchor center layer 3 id c15_0 run TdCellClick(player, 15, 0) keep open
		image "td:textures/gui/tile_build.png" at -221 -63 size 22x22 texture 28x28 anchor center layer 3 id c0_1 run TdCellClick(player, 0, 1) keep open
		image "td:textures/gui/tile_build.png" at -199 -63 size 22x22 texture 28x28 anchor center layer 3 id c1_1 run TdCellClick(player, 1, 1) keep open
		image "td:textures/gui/tile_build.png" at -177 -63 size 22x22 texture 28x28 anchor center layer 3 id c2_1 run TdCellClick(player, 2, 1) keep open
		image "td:textures/gui/tile_build.png" at -45 -63 size 22x22 texture 28x28 anchor center layer 3 id c8_1 run TdCellClick(player, 8, 1) keep open
		image "td:textures/gui/tile_build.png" at -23 -63 size 22x22 texture 28x28 anchor center layer 3 id c9_1 run TdCellClick(player, 9, 1) keep open
		image "td:textures/gui/tile_build.png" at -1 -63 size 22x22 texture 28x28 anchor center layer 3 id c10_1 run TdCellClick(player, 10, 1) keep open
		image "td:textures/gui/tile_build.png" at 21 -63 size 22x22 texture 28x28 anchor center layer 3 id c11_1 run TdCellClick(player, 11, 1) keep open
		image "td:textures/gui/tile_build.png" at 43 -63 size 22x22 texture 28x28 anchor center layer 3 id c12_1 run TdCellClick(player, 12, 1) keep open
		image "td:textures/gui/tile_build.png" at 65 -63 size 22x22 texture 28x28 anchor center layer 3 id c13_1 run TdCellClick(player, 13, 1) keep open
		image "td:textures/gui/tile_build.png" at 87 -63 size 22x22 texture 28x28 anchor center layer 3 id c14_1 run TdCellClick(player, 14, 1) keep open
		image "td:textures/gui/tile_build.png" at 109 -63 size 22x22 texture 28x28 anchor center layer 3 id c15_1 run TdCellClick(player, 15, 1) keep open
		image "td:textures/gui/tile_build.png" at -221 -41 size 22x22 texture 28x28 anchor center layer 3 id c0_2 run TdCellClick(player, 0, 2) keep open
		image "td:textures/gui/tile_build.png" at -199 -41 size 22x22 texture 28x28 anchor center layer 3 id c1_2 run TdCellClick(player, 1, 2) keep open
		image "td:textures/gui/tile_build.png" at -177 -41 size 22x22 texture 28x28 anchor center layer 3 id c2_2 run TdCellClick(player, 2, 2) keep open
		image "td:textures/gui/tile_build.png" at -133 -41 size 22x22 texture 28x28 anchor center layer 3 id c4_2 run TdCellClick(player, 4, 2) keep open
		image "td:textures/gui/tile_build.png" at -111 -41 size 22x22 texture 28x28 anchor center layer 3 id c5_2 run TdCellClick(player, 5, 2) keep open
		image "td:textures/gui/tile_build.png" at -89 -41 size 22x22 texture 28x28 anchor center layer 3 id c6_2 run TdCellClick(player, 6, 2) keep open
		image "td:textures/gui/tile_build.png" at -45 -41 size 22x22 texture 28x28 anchor center layer 3 id c8_2 run TdCellClick(player, 8, 2) keep open
		image "td:textures/gui/tile_build.png" at -23 -41 size 22x22 texture 28x28 anchor center layer 3 id c9_2 run TdCellClick(player, 9, 2) keep open
		image "td:textures/gui/tile_build.png" at -1 -41 size 22x22 texture 28x28 anchor center layer 3 id c10_2 run TdCellClick(player, 10, 2) keep open
		image "td:textures/gui/tile_build.png" at -221 -19 size 22x22 texture 28x28 anchor center layer 3 id c0_3 run TdCellClick(player, 0, 3) keep open
		image "td:textures/gui/tile_build.png" at -199 -19 size 22x22 texture 28x28 anchor center layer 3 id c1_3 run TdCellClick(player, 1, 3) keep open
		image "td:textures/gui/tile_build.png" at -177 -19 size 22x22 texture 28x28 anchor center layer 3 id c2_3 run TdCellClick(player, 2, 3) keep open
		image "td:textures/gui/tile_build.png" at -133 -19 size 22x22 texture 28x28 anchor center layer 3 id c4_3 run TdCellClick(player, 4, 3) keep open
		image "td:textures/gui/tile_build.png" at -111 -19 size 22x22 texture 28x28 anchor center layer 3 id c5_3 run TdCellClick(player, 5, 3) keep open
		image "td:textures/gui/tile_build.png" at -89 -19 size 22x22 texture 28x28 anchor center layer 3 id c6_3 run TdCellClick(player, 6, 3) keep open
		image "td:textures/gui/tile_build.png" at -45 -19 size 22x22 texture 28x28 anchor center layer 3 id c8_3 run TdCellClick(player, 8, 3) keep open
		image "td:textures/gui/tile_build.png" at -23 -19 size 22x22 texture 28x28 anchor center layer 3 id c9_3 run TdCellClick(player, 9, 3) keep open
		image "td:textures/gui/tile_build.png" at -1 -19 size 22x22 texture 28x28 anchor center layer 3 id c10_3 run TdCellClick(player, 10, 3) keep open
		image "td:textures/gui/tile_build.png" at 43 -19 size 22x22 texture 28x28 anchor center layer 3 id c12_3 run TdCellClick(player, 12, 3) keep open
		image "td:textures/gui/tile_build.png" at 65 -19 size 22x22 texture 28x28 anchor center layer 3 id c13_3 run TdCellClick(player, 13, 3) keep open
		image "td:textures/gui/tile_build.png" at 87 -19 size 22x22 texture 28x28 anchor center layer 3 id c14_3 run TdCellClick(player, 14, 3) keep open
		image "td:textures/gui/tile_build.png" at 109 -19 size 22x22 texture 28x28 anchor center layer 3 id c15_3 run TdCellClick(player, 15, 3) keep open
		image "td:textures/gui/tile_build.png" at -133 3 size 22x22 texture 28x28 anchor center layer 3 id c4_4 run TdCellClick(player, 4, 4) keep open
		image "td:textures/gui/tile_build.png" at -111 3 size 22x22 texture 28x28 anchor center layer 3 id c5_4 run TdCellClick(player, 5, 4) keep open
		image "td:textures/gui/tile_build.png" at -89 3 size 22x22 texture 28x28 anchor center layer 3 id c6_4 run TdCellClick(player, 6, 4) keep open
		image "td:textures/gui/tile_build.png" at -45 3 size 22x22 texture 28x28 anchor center layer 3 id c8_4 run TdCellClick(player, 8, 4) keep open
		image "td:textures/gui/tile_build.png" at -23 3 size 22x22 texture 28x28 anchor center layer 3 id c9_4 run TdCellClick(player, 9, 4) keep open
		image "td:textures/gui/tile_build.png" at -1 3 size 22x22 texture 28x28 anchor center layer 3 id c10_4 run TdCellClick(player, 10, 4) keep open
		image "td:textures/gui/tile_build.png" at 43 3 size 22x22 texture 28x28 anchor center layer 3 id c12_4 run TdCellClick(player, 12, 4) keep open
		image "td:textures/gui/tile_build.png" at 65 3 size 22x22 texture 28x28 anchor center layer 3 id c13_4 run TdCellClick(player, 13, 4) keep open
		image "td:textures/gui/tile_build.png" at 87 3 size 22x22 texture 28x28 anchor center layer 3 id c14_4 run TdCellClick(player, 14, 4) keep open
		image "td:textures/gui/tile_build.png" at 109 3 size 22x22 texture 28x28 anchor center layer 3 id c15_4 run TdCellClick(player, 15, 4) keep open
		image "td:textures/gui/tile_build.png" at -221 25 size 22x22 texture 28x28 anchor center layer 3 id c0_5 run TdCellClick(player, 0, 5) keep open
		image "td:textures/gui/tile_build.png" at -199 25 size 22x22 texture 28x28 anchor center layer 3 id c1_5 run TdCellClick(player, 1, 5) keep open
		image "td:textures/gui/tile_build.png" at -177 25 size 22x22 texture 28x28 anchor center layer 3 id c2_5 run TdCellClick(player, 2, 5) keep open
		image "td:textures/gui/tile_build.png" at -155 25 size 22x22 texture 28x28 anchor center layer 3 id c3_5 run TdCellClick(player, 3, 5) keep open
		image "td:textures/gui/tile_build.png" at -133 25 size 22x22 texture 28x28 anchor center layer 3 id c4_5 run TdCellClick(player, 4, 5) keep open
		image "td:textures/gui/tile_build.png" at -111 25 size 22x22 texture 28x28 anchor center layer 3 id c5_5 run TdCellClick(player, 5, 5) keep open
		image "td:textures/gui/tile_build.png" at -89 25 size 22x22 texture 28x28 anchor center layer 3 id c6_5 run TdCellClick(player, 6, 5) keep open
		image "td:textures/gui/tile_build.png" at -45 25 size 22x22 texture 28x28 anchor center layer 3 id c8_5 run TdCellClick(player, 8, 5) keep open
		image "td:textures/gui/tile_build.png" at -23 25 size 22x22 texture 28x28 anchor center layer 3 id c9_5 run TdCellClick(player, 9, 5) keep open
		image "td:textures/gui/tile_build.png" at -1 25 size 22x22 texture 28x28 anchor center layer 3 id c10_5 run TdCellClick(player, 10, 5) keep open
		image "td:textures/gui/tile_build.png" at 43 25 size 22x22 texture 28x28 anchor center layer 3 id c12_5 run TdCellClick(player, 12, 5) keep open
		image "td:textures/gui/tile_build.png" at 65 25 size 22x22 texture 28x28 anchor center layer 3 id c13_5 run TdCellClick(player, 13, 5) keep open
		image "td:textures/gui/tile_build.png" at 87 25 size 22x22 texture 28x28 anchor center layer 3 id c14_5 run TdCellClick(player, 14, 5) keep open
		image "td:textures/gui/tile_build.png" at 109 25 size 22x22 texture 28x28 anchor center layer 3 id c15_5 run TdCellClick(player, 15, 5) keep open
		image "td:textures/gui/tile_build.png" at -221 47 size 22x22 texture 28x28 anchor center layer 3 id c0_6 run TdCellClick(player, 0, 6) keep open
		image "td:textures/gui/tile_build.png" at -199 47 size 22x22 texture 28x28 anchor center layer 3 id c1_6 run TdCellClick(player, 1, 6) keep open
		image "td:textures/gui/tile_build.png" at -177 47 size 22x22 texture 28x28 anchor center layer 3 id c2_6 run TdCellClick(player, 2, 6) keep open
		image "td:textures/gui/tile_build.png" at -155 47 size 22x22 texture 28x28 anchor center layer 3 id c3_6 run TdCellClick(player, 3, 6) keep open
		image "td:textures/gui/tile_build.png" at -133 47 size 22x22 texture 28x28 anchor center layer 3 id c4_6 run TdCellClick(player, 4, 6) keep open
		image "td:textures/gui/tile_build.png" at -111 47 size 22x22 texture 28x28 anchor center layer 3 id c5_6 run TdCellClick(player, 5, 6) keep open
		image "td:textures/gui/tile_build.png" at -89 47 size 22x22 texture 28x28 anchor center layer 3 id c6_6 run TdCellClick(player, 6, 6) keep open
		image "td:textures/gui/tile_build.png" at 43 47 size 22x22 texture 28x28 anchor center layer 3 id c12_6 run TdCellClick(player, 12, 6) keep open
		image "td:textures/gui/tile_build.png" at 65 47 size 22x22 texture 28x28 anchor center layer 3 id c13_6 run TdCellClick(player, 13, 6) keep open
		image "td:textures/gui/tile_build.png" at 87 47 size 22x22 texture 28x28 anchor center layer 3 id c14_6 run TdCellClick(player, 14, 6) keep open
		image "td:textures/gui/tile_build.png" at 109 47 size 22x22 texture 28x28 anchor center layer 3 id c15_6 run TdCellClick(player, 15, 6) keep open
		image "td:textures/gui/tile_build.png" at -221 69 size 22x22 texture 28x28 anchor center layer 3 id c0_7 run TdCellClick(player, 0, 7) keep open
		image "td:textures/gui/tile_build.png" at -199 69 size 22x22 texture 28x28 anchor center layer 3 id c1_7 run TdCellClick(player, 1, 7) keep open
		image "td:textures/gui/tile_build.png" at -177 69 size 22x22 texture 28x28 anchor center layer 3 id c2_7 run TdCellClick(player, 2, 7) keep open
		image "td:textures/gui/tile_build.png" at -155 69 size 22x22 texture 28x28 anchor center layer 3 id c3_7 run TdCellClick(player, 3, 7) keep open
		image "td:textures/gui/tile_build.png" at -133 69 size 22x22 texture 28x28 anchor center layer 3 id c4_7 run TdCellClick(player, 4, 7) keep open
		image "td:textures/gui/tile_build.png" at -111 69 size 22x22 texture 28x28 anchor center layer 3 id c5_7 run TdCellClick(player, 5, 7) keep open
		image "td:textures/gui/tile_build.png" at -89 69 size 22x22 texture 28x28 anchor center layer 3 id c6_7 run TdCellClick(player, 6, 7) keep open
		image "td:textures/gui/tile_build.png" at -67 69 size 22x22 texture 28x28 anchor center layer 3 id c7_7 run TdCellClick(player, 7, 7) keep open
		image "td:textures/gui/tile_build.png" at -45 69 size 22x22 texture 28x28 anchor center layer 3 id c8_7 run TdCellClick(player, 8, 7) keep open
		image "td:textures/gui/tile_build.png" at -23 69 size 22x22 texture 28x28 anchor center layer 3 id c9_7 run TdCellClick(player, 9, 7) keep open
		image "td:textures/gui/tile_build.png" at -1 69 size 22x22 texture 28x28 anchor center layer 3 id c10_7 run TdCellClick(player, 10, 7) keep open
		image "td:textures/gui/tile_build.png" at 21 69 size 22x22 texture 28x28 anchor center layer 3 id c11_7 run TdCellClick(player, 11, 7) keep open
		image "td:textures/gui/tile_build.png" at 43 69 size 22x22 texture 28x28 anchor center layer 3 id c12_7 run TdCellClick(player, 12, 7) keep open
		image "td:textures/gui/tile_build.png" at 65 69 size 22x22 texture 28x28 anchor center layer 3 id c13_7 run TdCellClick(player, 13, 7) keep open
		image "td:textures/gui/tile_build.png" at 87 69 size 22x22 texture 28x28 anchor center layer 3 id c14_7 run TdCellClick(player, 14, 7) keep open
		image "td:textures/gui/tile_build.png" at 109 69 size 22x22 texture 28x28 anchor center layer 3 id c15_7 run TdCellClick(player, 15, 7) keep open

		# Пул звёзд уровней и специализаций 5А/5Б (до 32 башен)
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st1 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st2 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st3 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st4 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st5 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st6 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st7 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st8 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st9 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st10 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st11 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st12 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st13 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st14 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st15 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st16 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st17 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st18 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st19 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st20 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st21 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st22 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st23 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st24 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st25 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st26 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st27 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st28 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st29 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st30 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st31 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st32 hidden

		# 11 слотов обычных врагов + 1 слот Босса + тонкие HP-бары
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e1 hidden
		bar "ehp1" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e2 hidden
		bar "ehp2" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e3 hidden
		bar "ehp3" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e4 hidden
		bar "ehp4" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e5 hidden
		bar "ehp5" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e6 hidden
		bar "ehp6" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e7 hidden
		bar "ehp7" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e8 hidden
		bar "ehp8" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e9 hidden
		bar "ehp9" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e10 hidden
		bar "ehp10" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 3 size 20x20 texture 64x64 anchor center layer 7 id e11 hidden
		bar "ehp11" value 100 max 100 at -221 -8 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_boss.png" at -221 3 size 28x28 texture 64x64 anchor center layer 8 id e12 hidden
		bar "ehp12" value 100 max 100 at -221 -13 size 26x4 anchor center color #FFEF4444 background #CC1A0A0A layer 9 hidden

		# 6 летающих HD прожектайлов
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# Модальное окно выбора специализации ✦5★ (Путь А или Путь Б) на 4-м уровне башни!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ ВЫБОР ЭВОЛЮЦИИ 5★ (570з) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Путь А" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Описание А" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Ветка А (570з)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Путь Б" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Описание Б" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Ветка Б (570з)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Отмена" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Строка статуса + Оверлей победы/поражения + кнопка Бесконечного режима!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&bЛедяная цитадель: &f+12% дальность | &b[T] Приоритет целей &7| &64★→5★ Ветки А/Б" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lБАЗА ПАЛА!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fНажми &eR &f(рестарт) или &eM &f(меню)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dПродолжить этот же матч дальше по волнам 1..∞%nl%&7со всеми вашими башнями для рекорда в Топе!"

		# Нижняя панель: 9 HD башен + Приоритет цели [T], Продать [X], Авто, Курсор, Рестарт, Меню
		box at 0 121 size 468x40 anchor center color #EE090E1A gradient #EE111827 border #FF1E293B radius 6 shadow blur layer 11
		box at -218 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -186 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -154 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -122 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -90 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -58 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -26 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 6 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 38 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -218 106 size 26x2 anchor center color #FFFACC15 radius 1 id sel_bar hidden layer 13
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Эльфийская Баллиста &650з%nl%&8▪ &7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальн: &b78%nl%&6✦ 5А Шквал: &f2 цели сразу%nl%&b✦ 5Б Пронзатель: &fпробивает щит/уворот + урон быстрым"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Мортира «Вулкан» &695з%nl%&8▪ &7Урон: &f36 &c(Сплеш) &8| &7Дальн: &b74%nl%&6✦ 5А Напалм: &fмега-сплеш + мощный ожог%nl%&b✦ 5Б Кластер: &fx1.45 урона + контузия (стан)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Крио-Обелиск &685з%nl%&8▪ &7Аура: &f8 ур. &b(40% замедл. в радиусе 76)%nl%&6✦ 5А Стужа: &f55% замедл. + 18% заморозка%nl%&b✦ 5Б Хрупкий Лёд: &fвраги получают +30% урона от всех!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Аркан-Шпиль &6130з%nl%&8▪ &7Урон: &f32 &8| &7Дальн: &b106%nl%&6✦ 5А Убийца Боссов: &fx2.2 Боссам + 5% макс.HP%nl%&b✦ 5Б Сингулярность: &fсплеш + отброс мобов назад!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Плазмо-Тесла &6115з%nl%&8▪ &7Урон: &f20 &b(Цепь на 3 цели) &8| &7Дальн: &b86%nl%&6✦ 5А Цепной Шторм: &f6 целей + микро-стан%nl%&b✦ 5Б Сверхпроводник: &fx1.8 урон + сжигает щит и реген!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Рейлган «Сокол» &6150з%nl%&8▪ &7Урон: &f56 &c(Крит 25%) &8| &7Дальн: &b172%nl%&6✦ 5А Палач: &fкрит 45% x2.5 + Казнь <22% HP%nl%&b✦ 5Б Гаусс-Калибр: &f+35 дальн., x2.05 пробивной урон"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Чумной Реактор &6105з%nl%&8▪ &7Урон: &f12 + &aКислота (DOT) &8| &7Дальн: &b80%nl%&6✦ 5А Пандемия: &fзаражает всех врагов вокруг%nl%&b✦ 5Б Био-Взрыв: &fx1.5 яд + взрыв туши при смерти!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Монетный Двор &6140з%nl%&8▪ &7Доход: &6+28/+50/+80/+120з &7за волну%nl%&6✦ 5А Золотой Дворец: &f+185з и +1 HP базе%nl%&b✦ 5Б Центробанк: &f+130з + 12% вклада (до +290з!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] Боевой Маяк (Баффер) &6125з%nl%&8▪ &7Бафф-аура: &d+18..42% урона &7башням в радиусе 68%nl%&6✦ 5А Знамя Империи: &f+55% урон, ускор. стрельбы и +25з%nl%&b✦ 5Б Радар Наведения: &f+38% урон, +22% дальн., меткость!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aСтарт/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aСтарт волны / Скорость x1↔x2 &8[Space]"
		toggle "Авто" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aАвто-старт волн"
		toggle "Курсор" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bИконка выбранной башни у курсора &8[C]"
		button "&bЦель" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bРежим смены приоритета цели &8[T]%nl%&7Первый → Макс.HP → Слабый → Быстрый%nl%&8(На башне 5★ также работает прямой ЛКМ!)"
		button "&cПродать" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cПродать башню за 70% &8[X]"
		button "Заново" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eРестарт карты &8[R]"
		button "Меню" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eВыбор карты, Топ и База знаний &8[M]"

		# Привязанная к курсору иконка текущего инструмента
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap4(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Невидимый фон за экраном — клик в пустое место отвязывает инструмент и закрывает окно 5★
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Верхний HUD (волна, золото, HP, счёт + РАДАР СЛЕДУЮЩЕЙ ВОЛНЫ + режим/кооп)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eТекущая волна"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Личное золото"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cЗдоровье базы"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aОбщий счёт команды"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Радар следующей волны"
		text "&7След: &aСлаймы" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aДолина &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Тактическая рамка + HD карта 352x176 (текстура 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA22C55E border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_swamp.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ БОСС: %value%/%max%" shadow layer 14 hidden

		# Правая панель — Журнал событий (list без скроллбара)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Тактические радар-круги радиуса башен
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Сетка постройки 16x8 (клетка 22x22)
		image "td:textures/gui/tile_build.png" at -221 -85 size 22x22 texture 28x28 anchor center layer 3 id c0_0 run TdCellClick(player, 0, 0) keep open
		image "td:textures/gui/tile_build.png" at -155 -85 size 22x22 texture 28x28 anchor center layer 3 id c3_0 run TdCellClick(player, 3, 0) keep open
		image "td:textures/gui/tile_build.png" at -133 -85 size 22x22 texture 28x28 anchor center layer 3 id c4_0 run TdCellClick(player, 4, 0) keep open
		image "td:textures/gui/tile_build.png" at 21 -85 size 22x22 texture 28x28 anchor center layer 3 id c11_0 run TdCellClick(player, 11, 0) keep open
		image "td:textures/gui/tile_build.png" at 43 -85 size 22x22 texture 28x28 anchor center layer 3 id c12_0 run TdCellClick(player, 12, 0) keep open
		image "td:textures/gui/tile_build.png" at 65 -85 size 22x22 texture 28x28 anchor center layer 3 id c13_0 run TdCellClick(player, 13, 0) keep open
		image "td:textures/gui/tile_build.png" at 87 -85 size 22x22 texture 28x28 anchor center layer 3 id c14_0 run TdCellClick(player, 14, 0) keep open
		image "td:textures/gui/tile_build.png" at 109 -85 size 22x22 texture 28x28 anchor center layer 3 id c15_0 run TdCellClick(player, 15, 0) keep open
		image "td:textures/gui/tile_build.png" at -221 -63 size 22x22 texture 28x28 anchor center layer 3 id c0_1 run TdCellClick(player, 0, 1) keep open
		image "td:textures/gui/tile_build.png" at -199 -63 size 22x22 texture 28x28 anchor center layer 3 id c1_1 run TdCellClick(player, 1, 1) keep open
		image "td:textures/gui/tile_build.png" at -177 -63 size 22x22 texture 28x28 anchor center layer 3 id c2_1 run TdCellClick(player, 2, 1) keep open
		image "td:textures/gui/tile_build.png" at -155 -63 size 22x22 texture 28x28 anchor center layer 3 id c3_1 run TdCellClick(player, 3, 1) keep open
		image "td:textures/gui/tile_build.png" at -133 -63 size 22x22 texture 28x28 anchor center layer 3 id c4_1 run TdCellClick(player, 4, 1) keep open
		image "td:textures/gui/tile_build.png" at -89 -63 size 22x22 texture 28x28 anchor center layer 3 id c6_1 run TdCellClick(player, 6, 1) keep open
		image "td:textures/gui/tile_build.png" at -67 -63 size 22x22 texture 28x28 anchor center layer 3 id c7_1 run TdCellClick(player, 7, 1) keep open
		image "td:textures/gui/tile_build.png" at -45 -63 size 22x22 texture 28x28 anchor center layer 3 id c8_1 run TdCellClick(player, 8, 1) keep open
		image "td:textures/gui/tile_build.png" at -23 -63 size 22x22 texture 28x28 anchor center layer 3 id c9_1 run TdCellClick(player, 9, 1) keep open
		image "td:textures/gui/tile_build.png" at 21 -63 size 22x22 texture 28x28 anchor center layer 3 id c11_1 run TdCellClick(player, 11, 1) keep open
		image "td:textures/gui/tile_build.png" at 65 -63 size 22x22 texture 28x28 anchor center layer 3 id c13_1 run TdCellClick(player, 13, 1) keep open
		image "td:textures/gui/tile_build.png" at 87 -63 size 22x22 texture 28x28 anchor center layer 3 id c14_1 run TdCellClick(player, 14, 1) keep open
		image "td:textures/gui/tile_build.png" at 109 -63 size 22x22 texture 28x28 anchor center layer 3 id c15_1 run TdCellClick(player, 15, 1) keep open
		image "td:textures/gui/tile_build.png" at -67 -41 size 22x22 texture 28x28 anchor center layer 3 id c7_2 run TdCellClick(player, 7, 2) keep open
		image "td:textures/gui/tile_build.png" at -23 -41 size 22x22 texture 28x28 anchor center layer 3 id c9_2 run TdCellClick(player, 9, 2) keep open
		image "td:textures/gui/tile_build.png" at 43 -41 size 22x22 texture 28x28 anchor center layer 3 id c12_2 run TdCellClick(player, 12, 2) keep open
		image "td:textures/gui/tile_build.png" at 65 -41 size 22x22 texture 28x28 anchor center layer 3 id c13_2 run TdCellClick(player, 13, 2) keep open
		image "td:textures/gui/tile_build.png" at 87 -41 size 22x22 texture 28x28 anchor center layer 3 id c14_2 run TdCellClick(player, 14, 2) keep open
		image "td:textures/gui/tile_build.png" at 109 -41 size 22x22 texture 28x28 anchor center layer 3 id c15_2 run TdCellClick(player, 15, 2) keep open
		image "td:textures/gui/tile_build.png" at -221 -19 size 22x22 texture 28x28 anchor center layer 3 id c0_3 run TdCellClick(player, 0, 3) keep open
		image "td:textures/gui/tile_build.png" at -199 -19 size 22x22 texture 28x28 anchor center layer 3 id c1_3 run TdCellClick(player, 1, 3) keep open
		image "td:textures/gui/tile_build.png" at -177 -19 size 22x22 texture 28x28 anchor center layer 3 id c2_3 run TdCellClick(player, 2, 3) keep open
		image "td:textures/gui/tile_build.png" at -155 -19 size 22x22 texture 28x28 anchor center layer 3 id c3_3 run TdCellClick(player, 3, 3) keep open
		image "td:textures/gui/tile_build.png" at -133 -19 size 22x22 texture 28x28 anchor center layer 3 id c4_3 run TdCellClick(player, 4, 3) keep open
		image "td:textures/gui/tile_build.png" at -111 -19 size 22x22 texture 28x28 anchor center layer 3 id c5_3 run TdCellClick(player, 5, 3) keep open
		image "td:textures/gui/tile_build.png" at -89 -19 size 22x22 texture 28x28 anchor center layer 3 id c6_3 run TdCellClick(player, 6, 3) keep open
		image "td:textures/gui/tile_build.png" at -67 -19 size 22x22 texture 28x28 anchor center layer 3 id c7_3 run TdCellClick(player, 7, 3) keep open
		image "td:textures/gui/tile_build.png" at -23 -19 size 22x22 texture 28x28 anchor center layer 3 id c9_3 run TdCellClick(player, 9, 3) keep open
		image "td:textures/gui/tile_build.png" at 43 -19 size 22x22 texture 28x28 anchor center layer 3 id c12_3 run TdCellClick(player, 12, 3) keep open
		image "td:textures/gui/tile_build.png" at -221 3 size 22x22 texture 28x28 anchor center layer 3 id c0_4 run TdCellClick(player, 0, 4) keep open
		image "td:textures/gui/tile_build.png" at -199 3 size 22x22 texture 28x28 anchor center layer 3 id c1_4 run TdCellClick(player, 1, 4) keep open
		image "td:textures/gui/tile_build.png" at -133 3 size 22x22 texture 28x28 anchor center layer 3 id c4_4 run TdCellClick(player, 4, 4) keep open
		image "td:textures/gui/tile_build.png" at -111 3 size 22x22 texture 28x28 anchor center layer 3 id c5_4 run TdCellClick(player, 5, 4) keep open
		image "td:textures/gui/tile_build.png" at -45 3 size 22x22 texture 28x28 anchor center layer 3 id c8_4 run TdCellClick(player, 8, 4) keep open
		image "td:textures/gui/tile_build.png" at -23 3 size 22x22 texture 28x28 anchor center layer 3 id c9_4 run TdCellClick(player, 9, 4) keep open
		image "td:textures/gui/tile_build.png" at 21 3 size 22x22 texture 28x28 anchor center layer 3 id c11_4 run TdCellClick(player, 11, 4) keep open
		image "td:textures/gui/tile_build.png" at 43 3 size 22x22 texture 28x28 anchor center layer 3 id c12_4 run TdCellClick(player, 12, 4) keep open
		image "td:textures/gui/tile_build.png" at 87 3 size 22x22 texture 28x28 anchor center layer 3 id c14_4 run TdCellClick(player, 14, 4) keep open
		image "td:textures/gui/tile_build.png" at 109 3 size 22x22 texture 28x28 anchor center layer 3 id c15_4 run TdCellClick(player, 15, 4) keep open
		image "td:textures/gui/tile_build.png" at -221 25 size 22x22 texture 28x28 anchor center layer 3 id c0_5 run TdCellClick(player, 0, 5) keep open
		image "td:textures/gui/tile_build.png" at -199 25 size 22x22 texture 28x28 anchor center layer 3 id c1_5 run TdCellClick(player, 1, 5) keep open
		image "td:textures/gui/tile_build.png" at -177 25 size 22x22 texture 28x28 anchor center layer 3 id c2_5 run TdCellClick(player, 2, 5) keep open
		image "td:textures/gui/tile_build.png" at -133 25 size 22x22 texture 28x28 anchor center layer 3 id c4_5 run TdCellClick(player, 4, 5) keep open
		image "td:textures/gui/tile_build.png" at -111 25 size 22x22 texture 28x28 anchor center layer 3 id c5_5 run TdCellClick(player, 5, 5) keep open
		image "td:textures/gui/tile_build.png" at -89 25 size 22x22 texture 28x28 anchor center layer 3 id c6_5 run TdCellClick(player, 6, 5) keep open
		image "td:textures/gui/tile_build.png" at -45 25 size 22x22 texture 28x28 anchor center layer 3 id c8_5 run TdCellClick(player, 8, 5) keep open
		image "td:textures/gui/tile_build.png" at -23 25 size 22x22 texture 28x28 anchor center layer 3 id c9_5 run TdCellClick(player, 9, 5) keep open
		image "td:textures/gui/tile_build.png" at 21 25 size 22x22 texture 28x28 anchor center layer 3 id c11_5 run TdCellClick(player, 11, 5) keep open
		image "td:textures/gui/tile_build.png" at 43 25 size 22x22 texture 28x28 anchor center layer 3 id c12_5 run TdCellClick(player, 12, 5) keep open
		image "td:textures/gui/tile_build.png" at 109 25 size 22x22 texture 28x28 anchor center layer 3 id c15_5 run TdCellClick(player, 15, 5) keep open
		image "td:textures/gui/tile_build.png" at -221 47 size 22x22 texture 28x28 anchor center layer 3 id c0_6 run TdCellClick(player, 0, 6) keep open
		image "td:textures/gui/tile_build.png" at -199 47 size 22x22 texture 28x28 anchor center layer 3 id c1_6 run TdCellClick(player, 1, 6) keep open
		image "td:textures/gui/tile_build.png" at -177 47 size 22x22 texture 28x28 anchor center layer 3 id c2_6 run TdCellClick(player, 2, 6) keep open
		image "td:textures/gui/tile_build.png" at -155 47 size 22x22 texture 28x28 anchor center layer 3 id c3_6 run TdCellClick(player, 3, 6) keep open
		image "td:textures/gui/tile_build.png" at -89 47 size 22x22 texture 28x28 anchor center layer 3 id c6_6 run TdCellClick(player, 6, 6) keep open
		image "td:textures/gui/tile_build.png" at -67 47 size 22x22 texture 28x28 anchor center layer 3 id c7_6 run TdCellClick(player, 7, 6) keep open
		image "td:textures/gui/tile_build.png" at -45 47 size 22x22 texture 28x28 anchor center layer 3 id c8_6 run TdCellClick(player, 8, 6) keep open
		image "td:textures/gui/tile_build.png" at -23 47 size 22x22 texture 28x28 anchor center layer 3 id c9_6 run TdCellClick(player, 9, 6) keep open
		image "td:textures/gui/tile_build.png" at 21 47 size 22x22 texture 28x28 anchor center layer 3 id c11_6 run TdCellClick(player, 11, 6) keep open
		image "td:textures/gui/tile_build.png" at 43 47 size 22x22 texture 28x28 anchor center layer 3 id c12_6 run TdCellClick(player, 12, 6) keep open
		image "td:textures/gui/tile_build.png" at 109 47 size 22x22 texture 28x28 anchor center layer 3 id c15_6 run TdCellClick(player, 15, 6) keep open
		image "td:textures/gui/tile_build.png" at -221 69 size 22x22 texture 28x28 anchor center layer 3 id c0_7 run TdCellClick(player, 0, 7) keep open
		image "td:textures/gui/tile_build.png" at -199 69 size 22x22 texture 28x28 anchor center layer 3 id c1_7 run TdCellClick(player, 1, 7) keep open
		image "td:textures/gui/tile_build.png" at -177 69 size 22x22 texture 28x28 anchor center layer 3 id c2_7 run TdCellClick(player, 2, 7) keep open
		image "td:textures/gui/tile_build.png" at -155 69 size 22x22 texture 28x28 anchor center layer 3 id c3_7 run TdCellClick(player, 3, 7) keep open
		image "td:textures/gui/tile_build.png" at -133 69 size 22x22 texture 28x28 anchor center layer 3 id c4_7 run TdCellClick(player, 4, 7) keep open
		image "td:textures/gui/tile_build.png" at -111 69 size 22x22 texture 28x28 anchor center layer 3 id c5_7 run TdCellClick(player, 5, 7) keep open
		image "td:textures/gui/tile_build.png" at -89 69 size 22x22 texture 28x28 anchor center layer 3 id c6_7 run TdCellClick(player, 6, 7) keep open
		image "td:textures/gui/tile_build.png" at -67 69 size 22x22 texture 28x28 anchor center layer 3 id c7_7 run TdCellClick(player, 7, 7) keep open
		image "td:textures/gui/tile_build.png" at -45 69 size 22x22 texture 28x28 anchor center layer 3 id c8_7 run TdCellClick(player, 8, 7) keep open
		image "td:textures/gui/tile_build.png" at -23 69 size 22x22 texture 28x28 anchor center layer 3 id c9_7 run TdCellClick(player, 9, 7) keep open
		image "td:textures/gui/tile_build.png" at 87 69 size 22x22 texture 28x28 anchor center layer 3 id c14_7 run TdCellClick(player, 14, 7) keep open
		image "td:textures/gui/tile_build.png" at 109 69 size 22x22 texture 28x28 anchor center layer 3 id c15_7 run TdCellClick(player, 15, 7) keep open

		# Пул звёзд уровней и специализаций 5А/5Б (до 32 башен)
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st1 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st2 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st3 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st4 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st5 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st6 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st7 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st8 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st9 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st10 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st11 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st12 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st13 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st14 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st15 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st16 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st17 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st18 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st19 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st20 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st21 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st22 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st23 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st24 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st25 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st26 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st27 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st28 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st29 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st30 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st31 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st32 hidden

		# 11 слотов обычных врагов + 1 слот Босса + тонкие HP-бары
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e1 hidden
		bar "ehp1" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e2 hidden
		bar "ehp2" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e3 hidden
		bar "ehp3" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e4 hidden
		bar "ehp4" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e5 hidden
		bar "ehp5" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e6 hidden
		bar "ehp6" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e7 hidden
		bar "ehp7" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e8 hidden
		bar "ehp8" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e9 hidden
		bar "ehp9" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e10 hidden
		bar "ehp10" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -41 size 20x20 texture 64x64 anchor center layer 7 id e11 hidden
		bar "ehp11" value 100 max 100 at -221 -52 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_boss.png" at -221 -41 size 28x28 texture 64x64 anchor center layer 8 id e12 hidden
		bar "ehp12" value 100 max 100 at -221 -57 size 26x4 anchor center color #FFEF4444 background #CC1A0A0A layer 9 hidden

		# 6 летающих HD прожектайлов
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# Модальное окно выбора специализации ✦5★ (Путь А или Путь Б) на 4-м уровне башни!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ ВЫБОР ЭВОЛЮЦИИ 5★ (570з) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Путь А" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Описание А" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Ветка А (570з)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Путь Б" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Описание Б" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Ветка Б (570з)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Отмена" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Строка статуса + Оверлей победы/поражения + кнопка Бесконечного режима!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&2Проклятое болото: &f+20% золота за мобов | &cНа топях строить нельзя!" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lБАЗА ПАЛА!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fНажми &eR &f(рестарт) или &eM &f(меню)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dПродолжить этот же матч дальше по волнам 1..∞%nl%&7со всеми вашими башнями для рекорда в Топе!"

		# Нижняя панель: 9 HD башен + Приоритет цели [T], Продать [X], Авто, Курсор, Рестарт, Меню
		box at 0 121 size 468x40 anchor center color #EE090E1A gradient #EE111827 border #FF1E293B radius 6 shadow blur layer 11
		box at -218 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -186 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -154 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -122 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -90 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -58 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -26 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 6 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 38 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -218 106 size 26x2 anchor center color #FFFACC15 radius 1 id sel_bar hidden layer 13
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Эльфийская Баллиста &650з%nl%&8▪ &7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальн: &b78%nl%&6✦ 5А Шквал: &f2 цели сразу%nl%&b✦ 5Б Пронзатель: &fпробивает щит/уворот + урон быстрым"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Мортира «Вулкан» &695з%nl%&8▪ &7Урон: &f36 &c(Сплеш) &8| &7Дальн: &b74%nl%&6✦ 5А Напалм: &fмега-сплеш + мощный ожог%nl%&b✦ 5Б Кластер: &fx1.45 урона + контузия (стан)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Крио-Обелиск &685з%nl%&8▪ &7Аура: &f8 ур. &b(40% замедл. в радиусе 76)%nl%&6✦ 5А Стужа: &f55% замедл. + 18% заморозка%nl%&b✦ 5Б Хрупкий Лёд: &fвраги получают +30% урона от всех!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Аркан-Шпиль &6130з%nl%&8▪ &7Урон: &f32 &8| &7Дальн: &b106%nl%&6✦ 5А Убийца Боссов: &fx2.2 Боссам + 5% макс.HP%nl%&b✦ 5Б Сингулярность: &fсплеш + отброс мобов назад!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Плазмо-Тесла &6115з%nl%&8▪ &7Урон: &f20 &b(Цепь на 3 цели) &8| &7Дальн: &b86%nl%&6✦ 5А Цепной Шторм: &f6 целей + микро-стан%nl%&b✦ 5Б Сверхпроводник: &fx1.8 урон + сжигает щит и реген!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Рейлган «Сокол» &6150з%nl%&8▪ &7Урон: &f56 &c(Крит 25%) &8| &7Дальн: &b172%nl%&6✦ 5А Палач: &fкрит 45% x2.5 + Казнь <22% HP%nl%&b✦ 5Б Гаусс-Калибр: &f+35 дальн., x2.05 пробивной урон"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Чумной Реактор &6105з%nl%&8▪ &7Урон: &f12 + &aКислота (DOT) &8| &7Дальн: &b80%nl%&6✦ 5А Пандемия: &fзаражает всех врагов вокруг%nl%&b✦ 5Б Био-Взрыв: &fx1.5 яд + взрыв туши при смерти!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Монетный Двор &6140з%nl%&8▪ &7Доход: &6+28/+50/+80/+120з &7за волну%nl%&6✦ 5А Золотой Дворец: &f+185з и +1 HP базе%nl%&b✦ 5Б Центробанк: &f+130з + 12% вклада (до +290з!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] Боевой Маяк (Баффер) &6125з%nl%&8▪ &7Бафф-аура: &d+18..42% урона &7башням в радиусе 68%nl%&6✦ 5А Знамя Империи: &f+55% урон, ускор. стрельбы и +25з%nl%&b✦ 5Б Радар Наведения: &f+38% урон, +22% дальн., меткость!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aСтарт/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aСтарт волны / Скорость x1↔x2 &8[Space]"
		toggle "Авто" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aАвто-старт волн"
		toggle "Курсор" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bИконка выбранной башни у курсора &8[C]"
		button "&bЦель" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bРежим смены приоритета цели &8[T]%nl%&7Первый → Макс.HP → Слабый → Быстрый%nl%&8(На башне 5★ также работает прямой ЛКМ!)"
		button "&cПродать" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cПродать башню за 70% &8[X]"
		button "Заново" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eРестарт карты &8[R]"
		button "Меню" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eВыбор карты, Топ и База знаний &8[M]"

		# Привязанная к курсору иконка текущего инструмента
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap5(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Невидимый фон за экраном — клик в пустое место отвязывает инструмент и закрывает окно 5★
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Верхний HUD (волна, золото, HP, счёт + РАДАР СЛЕДУЮЩЕЙ ВОЛНЫ + режим/кооп)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eТекущая волна"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Личное золото"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cЗдоровье базы"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aОбщий счёт команды"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Радар следующей волны"
		text "&7След: &aСлаймы" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aДолина &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Тактическая рамка + HD карта 352x176 (текстура 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AAA855F7 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_void.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ БОСС: %value%/%max%" shadow layer 14 hidden

		# Правая панель — Журнал событий (list без скроллбара)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Тактические радар-круги радиуса башен
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Сетка постройки 16x8 (клетка 22x22)
		image "td:textures/gui/tile_build.png" at -155 -85 size 22x22 texture 28x28 anchor center layer 3 id c3_0 run TdCellClick(player, 3, 0) keep open
		image "td:textures/gui/tile_build.png" at -133 -85 size 22x22 texture 28x28 anchor center layer 3 id c4_0 run TdCellClick(player, 4, 0) keep open
		image "td:textures/gui/tile_build.png" at -45 -85 size 22x22 texture 28x28 anchor center layer 3 id c8_0 run TdCellClick(player, 8, 0) keep open
		image "td:textures/gui/tile_build.png" at -23 -85 size 22x22 texture 28x28 anchor center layer 3 id c9_0 run TdCellClick(player, 9, 0) keep open
		image "td:textures/gui/tile_build.png" at -1 -85 size 22x22 texture 28x28 anchor center layer 3 id c10_0 run TdCellClick(player, 10, 0) keep open
		image "td:textures/gui/tile_build.png" at 21 -85 size 22x22 texture 28x28 anchor center layer 3 id c11_0 run TdCellClick(player, 11, 0) keep open
		image "td:textures/gui/tile_build.png" at 43 -85 size 22x22 texture 28x28 anchor center layer 3 id c12_0 run TdCellClick(player, 12, 0) keep open
		image "td:textures/gui/tile_build.png" at -177 -63 size 22x22 texture 28x28 anchor center layer 3 id c2_1 run TdCellClick(player, 2, 1) keep open
		image "td:textures/gui/tile_build.png" at -155 -63 size 22x22 texture 28x28 anchor center layer 3 id c3_1 run TdCellClick(player, 3, 1) keep open
		image "td:textures/gui/tile_build.png" at -133 -63 size 22x22 texture 28x28 anchor center layer 3 id c4_1 run TdCellClick(player, 4, 1) keep open
		image "td:textures/gui/tile_build.png" at -67 -63 size 22x22 texture 28x28 anchor center layer 3 id c7_1 run TdCellClick(player, 7, 1) keep open
		image "td:textures/gui/tile_build.png" at -45 -63 size 22x22 texture 28x28 anchor center layer 3 id c8_1 run TdCellClick(player, 8, 1) keep open
		image "td:textures/gui/tile_build.png" at -23 -63 size 22x22 texture 28x28 anchor center layer 3 id c9_1 run TdCellClick(player, 9, 1) keep open
		image "td:textures/gui/tile_build.png" at -1 -63 size 22x22 texture 28x28 anchor center layer 3 id c10_1 run TdCellClick(player, 10, 1) keep open
		image "td:textures/gui/tile_build.png" at 21 -63 size 22x22 texture 28x28 anchor center layer 3 id c11_1 run TdCellClick(player, 11, 1) keep open
		image "td:textures/gui/tile_build.png" at 43 -63 size 22x22 texture 28x28 anchor center layer 3 id c12_1 run TdCellClick(player, 12, 1) keep open
		image "td:textures/gui/tile_build.png" at 65 -63 size 22x22 texture 28x28 anchor center layer 3 id c13_1 run TdCellClick(player, 13, 1) keep open
		image "td:textures/gui/tile_build.png" at 87 -63 size 22x22 texture 28x28 anchor center layer 3 id c14_1 run TdCellClick(player, 14, 1) keep open
		image "td:textures/gui/tile_build.png" at 109 -63 size 22x22 texture 28x28 anchor center layer 3 id c15_1 run TdCellClick(player, 15, 1) keep open
		image "td:textures/gui/tile_build.png" at -199 -41 size 22x22 texture 28x28 anchor center layer 3 id c1_2 run TdCellClick(player, 1, 2) keep open
		image "td:textures/gui/tile_build.png" at -177 -41 size 22x22 texture 28x28 anchor center layer 3 id c2_2 run TdCellClick(player, 2, 2) keep open
		image "td:textures/gui/tile_build.png" at -155 -41 size 22x22 texture 28x28 anchor center layer 3 id c3_2 run TdCellClick(player, 3, 2) keep open
		image "td:textures/gui/tile_build.png" at -133 -41 size 22x22 texture 28x28 anchor center layer 3 id c4_2 run TdCellClick(player, 4, 2) keep open
		image "td:textures/gui/tile_build.png" at -111 -41 size 22x22 texture 28x28 anchor center layer 3 id c5_2 run TdCellClick(player, 5, 2) keep open
		image "td:textures/gui/tile_build.png" at -89 -41 size 22x22 texture 28x28 anchor center layer 3 id c6_2 run TdCellClick(player, 6, 2) keep open
		image "td:textures/gui/tile_build.png" at -67 -41 size 22x22 texture 28x28 anchor center layer 3 id c7_2 run TdCellClick(player, 7, 2) keep open
		image "td:textures/gui/tile_build.png" at 43 -41 size 22x22 texture 28x28 anchor center layer 3 id c12_2 run TdCellClick(player, 12, 2) keep open
		image "td:textures/gui/tile_build.png" at 65 -41 size 22x22 texture 28x28 anchor center layer 3 id c13_2 run TdCellClick(player, 13, 2) keep open
		image "td:textures/gui/tile_build.png" at 87 -41 size 22x22 texture 28x28 anchor center layer 3 id c14_2 run TdCellClick(player, 14, 2) keep open
		image "td:textures/gui/tile_build.png" at 109 -41 size 22x22 texture 28x28 anchor center layer 3 id c15_2 run TdCellClick(player, 15, 2) keep open
		image "td:textures/gui/tile_build.png" at -111 -19 size 22x22 texture 28x28 anchor center layer 3 id c5_3 run TdCellClick(player, 5, 3) keep open
		image "td:textures/gui/tile_build.png" at -89 -19 size 22x22 texture 28x28 anchor center layer 3 id c6_3 run TdCellClick(player, 6, 3) keep open
		image "td:textures/gui/tile_build.png" at -67 -19 size 22x22 texture 28x28 anchor center layer 3 id c7_3 run TdCellClick(player, 7, 3) keep open
		image "td:textures/gui/tile_build.png" at -23 -19 size 22x22 texture 28x28 anchor center layer 3 id c9_3 run TdCellClick(player, 9, 3) keep open
		image "td:textures/gui/tile_build.png" at -1 -19 size 22x22 texture 28x28 anchor center layer 3 id c10_3 run TdCellClick(player, 10, 3) keep open
		image "td:textures/gui/tile_build.png" at 43 -19 size 22x22 texture 28x28 anchor center layer 3 id c12_3 run TdCellClick(player, 12, 3) keep open
		image "td:textures/gui/tile_build.png" at 65 -19 size 22x22 texture 28x28 anchor center layer 3 id c13_3 run TdCellClick(player, 13, 3) keep open
		image "td:textures/gui/tile_build.png" at 87 -19 size 22x22 texture 28x28 anchor center layer 3 id c14_3 run TdCellClick(player, 14, 3) keep open
		image "td:textures/gui/tile_build.png" at 109 -19 size 22x22 texture 28x28 anchor center layer 3 id c15_3 run TdCellClick(player, 15, 3) keep open
		image "td:textures/gui/tile_build.png" at -221 3 size 22x22 texture 28x28 anchor center layer 3 id c0_4 run TdCellClick(player, 0, 4) keep open
		image "td:textures/gui/tile_build.png" at -199 3 size 22x22 texture 28x28 anchor center layer 3 id c1_4 run TdCellClick(player, 1, 4) keep open
		image "td:textures/gui/tile_build.png" at -177 3 size 22x22 texture 28x28 anchor center layer 3 id c2_4 run TdCellClick(player, 2, 4) keep open
		image "td:textures/gui/tile_build.png" at -155 3 size 22x22 texture 28x28 anchor center layer 3 id c3_4 run TdCellClick(player, 3, 4) keep open
		image "td:textures/gui/tile_build.png" at -111 3 size 22x22 texture 28x28 anchor center layer 3 id c5_4 run TdCellClick(player, 5, 4) keep open
		image "td:textures/gui/tile_build.png" at -89 3 size 22x22 texture 28x28 anchor center layer 3 id c6_4 run TdCellClick(player, 6, 4) keep open
		image "td:textures/gui/tile_build.png" at -67 3 size 22x22 texture 28x28 anchor center layer 3 id c7_4 run TdCellClick(player, 7, 4) keep open
		image "td:textures/gui/tile_build.png" at -23 3 size 22x22 texture 28x28 anchor center layer 3 id c9_4 run TdCellClick(player, 9, 4) keep open
		image "td:textures/gui/tile_build.png" at -1 3 size 22x22 texture 28x28 anchor center layer 3 id c10_4 run TdCellClick(player, 10, 4) keep open
		image "td:textures/gui/tile_build.png" at -177 25 size 22x22 texture 28x28 anchor center layer 3 id c2_5 run TdCellClick(player, 2, 5) keep open
		image "td:textures/gui/tile_build.png" at -155 25 size 22x22 texture 28x28 anchor center layer 3 id c3_5 run TdCellClick(player, 3, 5) keep open
		image "td:textures/gui/tile_build.png" at -23 25 size 22x22 texture 28x28 anchor center layer 3 id c9_5 run TdCellClick(player, 9, 5) keep open
		image "td:textures/gui/tile_build.png" at -1 25 size 22x22 texture 28x28 anchor center layer 3 id c10_5 run TdCellClick(player, 10, 5) keep open
		image "td:textures/gui/tile_build.png" at 21 25 size 22x22 texture 28x28 anchor center layer 3 id c11_5 run TdCellClick(player, 11, 5) keep open
		image "td:textures/gui/tile_build.png" at 43 25 size 22x22 texture 28x28 anchor center layer 3 id c12_5 run TdCellClick(player, 12, 5) keep open
		image "td:textures/gui/tile_build.png" at 65 25 size 22x22 texture 28x28 anchor center layer 3 id c13_5 run TdCellClick(player, 13, 5) keep open
		image "td:textures/gui/tile_build.png" at 87 25 size 22x22 texture 28x28 anchor center layer 3 id c14_5 run TdCellClick(player, 14, 5) keep open
		image "td:textures/gui/tile_build.png" at 109 25 size 22x22 texture 28x28 anchor center layer 3 id c15_5 run TdCellClick(player, 15, 5) keep open
		image "td:textures/gui/tile_build.png" at -155 47 size 22x22 texture 28x28 anchor center layer 3 id c3_6 run TdCellClick(player, 3, 6) keep open
		image "td:textures/gui/tile_build.png" at -133 47 size 22x22 texture 28x28 anchor center layer 3 id c4_6 run TdCellClick(player, 4, 6) keep open
		image "td:textures/gui/tile_build.png" at -111 47 size 22x22 texture 28x28 anchor center layer 3 id c5_6 run TdCellClick(player, 5, 6) keep open
		image "td:textures/gui/tile_build.png" at -89 47 size 22x22 texture 28x28 anchor center layer 3 id c6_6 run TdCellClick(player, 6, 6) keep open
		image "td:textures/gui/tile_build.png" at -67 47 size 22x22 texture 28x28 anchor center layer 3 id c7_6 run TdCellClick(player, 7, 6) keep open
		image "td:textures/gui/tile_build.png" at -45 47 size 22x22 texture 28x28 anchor center layer 3 id c8_6 run TdCellClick(player, 8, 6) keep open
		image "td:textures/gui/tile_build.png" at 21 47 size 22x22 texture 28x28 anchor center layer 3 id c11_6 run TdCellClick(player, 11, 6) keep open
		image "td:textures/gui/tile_build.png" at 43 47 size 22x22 texture 28x28 anchor center layer 3 id c12_6 run TdCellClick(player, 12, 6) keep open
		image "td:textures/gui/tile_build.png" at 65 47 size 22x22 texture 28x28 anchor center layer 3 id c13_6 run TdCellClick(player, 13, 6) keep open
		image "td:textures/gui/tile_build.png" at -155 69 size 22x22 texture 28x28 anchor center layer 3 id c3_7 run TdCellClick(player, 3, 7) keep open
		image "td:textures/gui/tile_build.png" at -133 69 size 22x22 texture 28x28 anchor center layer 3 id c4_7 run TdCellClick(player, 4, 7) keep open
		image "td:textures/gui/tile_build.png" at -45 69 size 22x22 texture 28x28 anchor center layer 3 id c8_7 run TdCellClick(player, 8, 7) keep open
		image "td:textures/gui/tile_build.png" at -1 69 size 22x22 texture 28x28 anchor center layer 3 id c10_7 run TdCellClick(player, 10, 7) keep open
		image "td:textures/gui/tile_build.png" at 21 69 size 22x22 texture 28x28 anchor center layer 3 id c11_7 run TdCellClick(player, 11, 7) keep open
		image "td:textures/gui/tile_build.png" at 43 69 size 22x22 texture 28x28 anchor center layer 3 id c12_7 run TdCellClick(player, 12, 7) keep open
		image "td:textures/gui/tile_build.png" at 65 69 size 22x22 texture 28x28 anchor center layer 3 id c13_7 run TdCellClick(player, 13, 7) keep open
		image "td:textures/gui/tile_build.png" at 87 69 size 22x22 texture 28x28 anchor center layer 3 id c14_7 run TdCellClick(player, 14, 7) keep open
		image "td:textures/gui/tile_build.png" at 109 69 size 22x22 texture 28x28 anchor center layer 3 id c15_7 run TdCellClick(player, 15, 7) keep open

		# Пул звёзд уровней и специализаций 5А/5Б (до 32 башен)
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st1 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st2 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st3 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st4 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st5 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st6 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st7 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st8 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st9 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st10 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st11 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st12 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st13 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st14 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st15 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st16 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st17 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st18 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st19 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st20 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st21 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st22 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st23 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st24 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st25 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st26 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st27 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st28 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st29 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st30 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st31 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st32 hidden

		# 11 слотов обычных врагов + 1 слот Босса + тонкие HP-бары
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e1 hidden
		bar "ehp1" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e2 hidden
		bar "ehp2" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e3 hidden
		bar "ehp3" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e4 hidden
		bar "ehp4" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e5 hidden
		bar "ehp5" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e6 hidden
		bar "ehp6" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e7 hidden
		bar "ehp7" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e8 hidden
		bar "ehp8" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e9 hidden
		bar "ehp9" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e10 hidden
		bar "ehp10" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 -19 size 20x20 texture 64x64 anchor center layer 7 id e11 hidden
		bar "ehp11" value 100 max 100 at -221 -30 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_boss.png" at -221 -19 size 28x28 texture 64x64 anchor center layer 8 id e12 hidden
		bar "ehp12" value 100 max 100 at -221 -35 size 26x4 anchor center color #FFEF4444 background #CC1A0A0A layer 9 hidden

		# 6 летающих HD прожектайлов
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# Модальное окно выбора специализации ✦5★ (Путь А или Путь Б) на 4-м уровне башни!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ ВЫБОР ЭВОЛЮЦИИ 5★ (570з) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Путь А" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Описание А" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Ветка А (570з)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Путь Б" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Описание Б" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Ветка Б (570з)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Отмена" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Строка статуса + Оверлей победы/поражения + кнопка Бесконечного режима!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&dНебесный разлом [ХАРДКОР]: &fx1.5 очков рекорда | &cНа обрывах строить нельзя!" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lБАЗА ПАЛА!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fНажми &eR &f(рестарт) или &eM &f(меню)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dПродолжить этот же матч дальше по волнам 1..∞%nl%&7со всеми вашими башнями для рекорда в Топе!"

		# Нижняя панель: 9 HD башен + Приоритет цели [T], Продать [X], Авто, Курсор, Рестарт, Меню
		box at 0 121 size 468x40 anchor center color #EE090E1A gradient #EE111827 border #FF1E293B radius 6 shadow blur layer 11
		box at -218 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -186 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -154 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -122 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -90 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -58 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -26 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 6 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 38 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -218 106 size 26x2 anchor center color #FFFACC15 radius 1 id sel_bar hidden layer 13
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Эльфийская Баллиста &650з%nl%&8▪ &7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальн: &b78%nl%&6✦ 5А Шквал: &f2 цели сразу%nl%&b✦ 5Б Пронзатель: &fпробивает щит/уворот + урон быстрым"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Мортира «Вулкан» &695з%nl%&8▪ &7Урон: &f36 &c(Сплеш) &8| &7Дальн: &b74%nl%&6✦ 5А Напалм: &fмега-сплеш + мощный ожог%nl%&b✦ 5Б Кластер: &fx1.45 урона + контузия (стан)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Крио-Обелиск &685з%nl%&8▪ &7Аура: &f8 ур. &b(40% замедл. в радиусе 76)%nl%&6✦ 5А Стужа: &f55% замедл. + 18% заморозка%nl%&b✦ 5Б Хрупкий Лёд: &fвраги получают +30% урона от всех!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Аркан-Шпиль &6130з%nl%&8▪ &7Урон: &f32 &8| &7Дальн: &b106%nl%&6✦ 5А Убийца Боссов: &fx2.2 Боссам + 5% макс.HP%nl%&b✦ 5Б Сингулярность: &fсплеш + отброс мобов назад!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Плазмо-Тесла &6115з%nl%&8▪ &7Урон: &f20 &b(Цепь на 3 цели) &8| &7Дальн: &b86%nl%&6✦ 5А Цепной Шторм: &f6 целей + микро-стан%nl%&b✦ 5Б Сверхпроводник: &fx1.8 урон + сжигает щит и реген!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Рейлган «Сокол» &6150з%nl%&8▪ &7Урон: &f56 &c(Крит 25%) &8| &7Дальн: &b172%nl%&6✦ 5А Палач: &fкрит 45% x2.5 + Казнь <22% HP%nl%&b✦ 5Б Гаусс-Калибр: &f+35 дальн., x2.05 пробивной урон"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Чумной Реактор &6105з%nl%&8▪ &7Урон: &f12 + &aКислота (DOT) &8| &7Дальн: &b80%nl%&6✦ 5А Пандемия: &fзаражает всех врагов вокруг%nl%&b✦ 5Б Био-Взрыв: &fx1.5 яд + взрыв туши при смерти!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Монетный Двор &6140з%nl%&8▪ &7Доход: &6+28/+50/+80/+120з &7за волну%nl%&6✦ 5А Золотой Дворец: &f+185з и +1 HP базе%nl%&b✦ 5Б Центробанк: &f+130з + 12% вклада (до +290з!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] Боевой Маяк (Баффер) &6125з%nl%&8▪ &7Бафф-аура: &d+18..42% урона &7башням в радиусе 68%nl%&6✦ 5А Знамя Империи: &f+55% урон, ускор. стрельбы и +25з%nl%&b✦ 5Б Радар Наведения: &f+38% урон, +22% дальн., меткость!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aСтарт/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aСтарт волны / Скорость x1↔x2 &8[Space]"
		toggle "Авто" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aАвто-старт волн"
		toggle "Курсор" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bИконка выбранной башни у курсора &8[C]"
		button "&bЦель" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bРежим смены приоритета цели &8[T]%nl%&7Первый → Макс.HP → Слабый → Быстрый%nl%&8(На башне 5★ также работает прямой ЛКМ!)"
		button "&cПродать" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cПродать башню за 70% &8[X]"
		button "Заново" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eРестарт карты &8[R]"
		button "Меню" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eВыбор карты, Топ и База знаний &8[M]"

		# Привязанная к курсору иконка текущего инструмента
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap6(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Невидимый фон за экраном — клик в пустое место отвязывает инструмент и закрывает окно 5★
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Верхний HUD (волна, золото, HP, счёт + РАДАР СЛЕДУЮЩЕЙ ВОЛНЫ + режим/кооп)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eТекущая волна"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Личное золото"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cЗдоровье базы"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aОбщий счёт команды"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Радар следующей волны"
		text "&7След: &aСлаймы" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aДолина &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Тактическая рамка + HD карта 352x176 (текстура 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA06B6D4 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_nexus.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ БОСС: %value%/%max%" shadow layer 14 hidden

		# Интерактивные индикаторы и подсказки Телепортаторов (Портал А — Голубой, Портал Б — Янтарный)
		box at -199 3 size 22x22 anchor center color #00000000 layer 4 id tp_a_in run TdClearTool(player) keep open tooltip "&b&l🌀 Портал А [ВХОД]%nl%&8▪ &7Мгновенно переносит мобов на%nl%&7  Восточный остров &b(▶А справа внизу)%nl%&b⚡ Фазовый варп: &fснимает замедление и лечит 5% макс.HP"
		text "&b&lА▶" at -199 10 anchor center shadow scale 0.6 layer 5
		box at 87 47 size 22x22 anchor center color #00000000 layer 4 id tp_a_out run TdClearTool(player) keep open tooltip "&b&l🌀 Портал А [ВЫХОД]%nl%&8▪ &7Сюда выходят враги из &bПортала А▶%nl%&8▪ &7Далее маршрут идёт вверх и влево к &6Порталу Б▶"
		text "&b&l▶А" at 87 54 anchor center shadow scale 0.6 layer 5
		box at -1 -19 size 22x22 anchor center color #00000000 layer 4 id tp_b_in run TdClearTool(player) keep open tooltip "&6&l🌀 Портал Б [ВХОД]%nl%&8▪ &7Мгновенно переносит мобов в%nl%&7  Центральное Святилище &6(▶Б слева вверху)%nl%&6⚡ Фазовый варп: &fснимает замедление и лечит 5% макс.HP"
		text "&6&lБ▶" at -1 -12 anchor center shadow scale 0.6 layer 5
		box at -177 -63 size 22x22 anchor center color #00000000 layer 4 id tp_b_out run TdClearTool(player) keep open tooltip "&6&l🌀 Портал Б [ВЫХОД]%nl%&8▪ &7Финальный сектор! Отсюда мобы идут%nl%&7  по мосту и вниз прямо к Центральной Базе!"
		text "&6&l▶Б" at -177 -56 anchor center shadow scale 0.6 layer 5

		# Правая панель — Журнал событий (list без скроллбара)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ СОБЫТИЯ" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Тактические радар-круги радиуса башен
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Сетка постройки 16x8 (клетка 22x22)
		image "td:textures/gui/tile_build.png" at -199 -85 size 22x22 texture 28x28 anchor center layer 3 id c1_0 run TdCellClick(player, 1, 0) keep open
		image "td:textures/gui/tile_build.png" at -177 -85 size 22x22 texture 28x28 anchor center layer 3 id c2_0 run TdCellClick(player, 2, 0) keep open
		image "td:textures/gui/tile_build.png" at -155 -85 size 22x22 texture 28x28 anchor center layer 3 id c3_0 run TdCellClick(player, 3, 0) keep open
		image "td:textures/gui/tile_build.png" at -133 -85 size 22x22 texture 28x28 anchor center layer 3 id c4_0 run TdCellClick(player, 4, 0) keep open
		image "td:textures/gui/tile_build.png" at -111 -85 size 22x22 texture 28x28 anchor center layer 3 id c5_0 run TdCellClick(player, 5, 0) keep open
		image "td:textures/gui/tile_build.png" at -89 -85 size 22x22 texture 28x28 anchor center layer 3 id c6_0 run TdCellClick(player, 6, 0) keep open
		image "td:textures/gui/tile_build.png" at -67 -85 size 22x22 texture 28x28 anchor center layer 3 id c7_0 run TdCellClick(player, 7, 0) keep open
		image "td:textures/gui/tile_build.png" at -23 -85 size 22x22 texture 28x28 anchor center layer 3 id c9_0 run TdCellClick(player, 9, 0) keep open
		image "td:textures/gui/tile_build.png" at -1 -85 size 22x22 texture 28x28 anchor center layer 3 id c10_0 run TdCellClick(player, 10, 0) keep open
		image "td:textures/gui/tile_build.png" at 21 -85 size 22x22 texture 28x28 anchor center layer 3 id c11_0 run TdCellClick(player, 11, 0) keep open
		image "td:textures/gui/tile_build.png" at 43 -85 size 22x22 texture 28x28 anchor center layer 3 id c12_0 run TdCellClick(player, 12, 0) keep open
		image "td:textures/gui/tile_build.png" at 65 -85 size 22x22 texture 28x28 anchor center layer 3 id c13_0 run TdCellClick(player, 13, 0) keep open
		image "td:textures/gui/tile_build.png" at 87 -85 size 22x22 texture 28x28 anchor center layer 3 id c14_0 run TdCellClick(player, 14, 0) keep open
		image "td:textures/gui/tile_build.png" at -199 -63 size 22x22 texture 28x28 anchor center layer 3 id c1_1 run TdCellClick(player, 1, 1) keep open
		image "td:textures/gui/tile_build.png" at -23 -63 size 22x22 texture 28x28 anchor center layer 3 id c9_1 run TdCellClick(player, 9, 1) keep open
		image "td:textures/gui/tile_build.png" at 109 -63 size 22x22 texture 28x28 anchor center layer 3 id c15_1 run TdCellClick(player, 15, 1) keep open
		image "td:textures/gui/tile_build.png" at -221 -41 size 22x22 texture 28x28 anchor center layer 3 id c0_2 run TdCellClick(player, 0, 2) keep open
		image "td:textures/gui/tile_build.png" at -155 -41 size 22x22 texture 28x28 anchor center layer 3 id c3_2 run TdCellClick(player, 3, 2) keep open
		image "td:textures/gui/tile_build.png" at -133 -41 size 22x22 texture 28x28 anchor center layer 3 id c4_2 run TdCellClick(player, 4, 2) keep open
		image "td:textures/gui/tile_build.png" at -111 -41 size 22x22 texture 28x28 anchor center layer 3 id c5_2 run TdCellClick(player, 5, 2) keep open
		image "td:textures/gui/tile_build.png" at -89 -41 size 22x22 texture 28x28 anchor center layer 3 id c6_2 run TdCellClick(player, 6, 2) keep open
		image "td:textures/gui/tile_build.png" at -23 -41 size 22x22 texture 28x28 anchor center layer 3 id c9_2 run TdCellClick(player, 9, 2) keep open
		image "td:textures/gui/tile_build.png" at 21 -41 size 22x22 texture 28x28 anchor center layer 3 id c11_2 run TdCellClick(player, 11, 2) keep open
		image "td:textures/gui/tile_build.png" at 43 -41 size 22x22 texture 28x28 anchor center layer 3 id c12_2 run TdCellClick(player, 12, 2) keep open
		image "td:textures/gui/tile_build.png" at 65 -41 size 22x22 texture 28x28 anchor center layer 3 id c13_2 run TdCellClick(player, 13, 2) keep open
		image "td:textures/gui/tile_build.png" at 109 -41 size 22x22 texture 28x28 anchor center layer 3 id c15_2 run TdCellClick(player, 15, 2) keep open
		image "td:textures/gui/tile_build.png" at -221 -19 size 22x22 texture 28x28 anchor center layer 3 id c0_3 run TdCellClick(player, 0, 3) keep open
		image "td:textures/gui/tile_build.png" at -199 -19 size 22x22 texture 28x28 anchor center layer 3 id c1_3 run TdCellClick(player, 1, 3) keep open
		image "td:textures/gui/tile_build.png" at -177 -19 size 22x22 texture 28x28 anchor center layer 3 id c2_3 run TdCellClick(player, 2, 3) keep open
		image "td:textures/gui/tile_build.png" at -155 -19 size 22x22 texture 28x28 anchor center layer 3 id c3_3 run TdCellClick(player, 3, 3) keep open
		image "td:textures/gui/tile_build.png" at -133 -19 size 22x22 texture 28x28 anchor center layer 3 id c4_3 run TdCellClick(player, 4, 3) keep open
		image "td:textures/gui/tile_build.png" at -89 -19 size 22x22 texture 28x28 anchor center layer 3 id c6_3 run TdCellClick(player, 6, 3) keep open
		image "td:textures/gui/tile_build.png" at -45 -19 size 22x22 texture 28x28 anchor center layer 3 id c8_3 run TdCellClick(player, 8, 3) keep open
		image "td:textures/gui/tile_build.png" at -23 -19 size 22x22 texture 28x28 anchor center layer 3 id c9_3 run TdCellClick(player, 9, 3) keep open
		image "td:textures/gui/tile_build.png" at 21 -19 size 22x22 texture 28x28 anchor center layer 3 id c11_3 run TdCellClick(player, 11, 3) keep open
		image "td:textures/gui/tile_build.png" at 43 -19 size 22x22 texture 28x28 anchor center layer 3 id c12_3 run TdCellClick(player, 12, 3) keep open
		image "td:textures/gui/tile_build.png" at 65 -19 size 22x22 texture 28x28 anchor center layer 3 id c13_3 run TdCellClick(player, 13, 3) keep open
		image "td:textures/gui/tile_build.png" at 109 -19 size 22x22 texture 28x28 anchor center layer 3 id c15_3 run TdCellClick(player, 15, 3) keep open
		image "td:textures/gui/tile_build.png" at -221 3 size 22x22 texture 28x28 anchor center layer 3 id c0_4 run TdCellClick(player, 0, 4) keep open
		image "td:textures/gui/tile_build.png" at -89 3 size 22x22 texture 28x28 anchor center layer 3 id c6_4 run TdCellClick(player, 6, 4) keep open
		image "td:textures/gui/tile_build.png" at -45 3 size 22x22 texture 28x28 anchor center layer 3 id c8_4 run TdCellClick(player, 8, 4) keep open
		image "td:textures/gui/tile_build.png" at 21 3 size 22x22 texture 28x28 anchor center layer 3 id c11_4 run TdCellClick(player, 11, 4) keep open
		image "td:textures/gui/tile_build.png" at 43 3 size 22x22 texture 28x28 anchor center layer 3 id c12_4 run TdCellClick(player, 12, 4) keep open
		image "td:textures/gui/tile_build.png" at 65 3 size 22x22 texture 28x28 anchor center layer 3 id c13_4 run TdCellClick(player, 13, 4) keep open
		image "td:textures/gui/tile_build.png" at 109 3 size 22x22 texture 28x28 anchor center layer 3 id c15_4 run TdCellClick(player, 15, 4) keep open
		image "td:textures/gui/tile_build.png" at -221 25 size 22x22 texture 28x28 anchor center layer 3 id c0_5 run TdCellClick(player, 0, 5) keep open
		image "td:textures/gui/tile_build.png" at -199 25 size 22x22 texture 28x28 anchor center layer 3 id c1_5 run TdCellClick(player, 1, 5) keep open
		image "td:textures/gui/tile_build.png" at -177 25 size 22x22 texture 28x28 anchor center layer 3 id c2_5 run TdCellClick(player, 2, 5) keep open
		image "td:textures/gui/tile_build.png" at -155 25 size 22x22 texture 28x28 anchor center layer 3 id c3_5 run TdCellClick(player, 3, 5) keep open
		image "td:textures/gui/tile_build.png" at -89 25 size 22x22 texture 28x28 anchor center layer 3 id c6_5 run TdCellClick(player, 6, 5) keep open
		image "td:textures/gui/tile_build.png" at -45 25 size 22x22 texture 28x28 anchor center layer 3 id c8_5 run TdCellClick(player, 8, 5) keep open
		image "td:textures/gui/tile_build.png" at -23 25 size 22x22 texture 28x28 anchor center layer 3 id c9_5 run TdCellClick(player, 9, 5) keep open
		image "td:textures/gui/tile_build.png" at -1 25 size 22x22 texture 28x28 anchor center layer 3 id c10_5 run TdCellClick(player, 10, 5) keep open
		image "td:textures/gui/tile_build.png" at 21 25 size 22x22 texture 28x28 anchor center layer 3 id c11_5 run TdCellClick(player, 11, 5) keep open
		image "td:textures/gui/tile_build.png" at 65 25 size 22x22 texture 28x28 anchor center layer 3 id c13_5 run TdCellClick(player, 13, 5) keep open
		image "td:textures/gui/tile_build.png" at 109 25 size 22x22 texture 28x28 anchor center layer 3 id c15_5 run TdCellClick(player, 15, 5) keep open
		image "td:textures/gui/tile_build.png" at -89 47 size 22x22 texture 28x28 anchor center layer 3 id c6_6 run TdCellClick(player, 6, 6) keep open
		image "td:textures/gui/tile_build.png" at 65 47 size 22x22 texture 28x28 anchor center layer 3 id c13_6 run TdCellClick(player, 13, 6) keep open
		image "td:textures/gui/tile_build.png" at 109 47 size 22x22 texture 28x28 anchor center layer 3 id c15_6 run TdCellClick(player, 15, 6) keep open
		image "td:textures/gui/tile_build.png" at -221 69 size 22x22 texture 28x28 anchor center layer 3 id c0_7 run TdCellClick(player, 0, 7) keep open
		image "td:textures/gui/tile_build.png" at -199 69 size 22x22 texture 28x28 anchor center layer 3 id c1_7 run TdCellClick(player, 1, 7) keep open
		image "td:textures/gui/tile_build.png" at -177 69 size 22x22 texture 28x28 anchor center layer 3 id c2_7 run TdCellClick(player, 2, 7) keep open
		image "td:textures/gui/tile_build.png" at -155 69 size 22x22 texture 28x28 anchor center layer 3 id c3_7 run TdCellClick(player, 3, 7) keep open
		image "td:textures/gui/tile_build.png" at -133 69 size 22x22 texture 28x28 anchor center layer 3 id c4_7 run TdCellClick(player, 4, 7) keep open
		image "td:textures/gui/tile_build.png" at -89 69 size 22x22 texture 28x28 anchor center layer 3 id c6_7 run TdCellClick(player, 6, 7) keep open
		image "td:textures/gui/tile_build.png" at -67 69 size 22x22 texture 28x28 anchor center layer 3 id c7_7 run TdCellClick(player, 7, 7) keep open
		image "td:textures/gui/tile_build.png" at -45 69 size 22x22 texture 28x28 anchor center layer 3 id c8_7 run TdCellClick(player, 8, 7) keep open
		image "td:textures/gui/tile_build.png" at -23 69 size 22x22 texture 28x28 anchor center layer 3 id c9_7 run TdCellClick(player, 9, 7) keep open
		image "td:textures/gui/tile_build.png" at -1 69 size 22x22 texture 28x28 anchor center layer 3 id c10_7 run TdCellClick(player, 10, 7) keep open
		image "td:textures/gui/tile_build.png" at 21 69 size 22x22 texture 28x28 anchor center layer 3 id c11_7 run TdCellClick(player, 11, 7) keep open
		image "td:textures/gui/tile_build.png" at 65 69 size 22x22 texture 28x28 anchor center layer 3 id c13_7 run TdCellClick(player, 13, 7) keep open
		image "td:textures/gui/tile_build.png" at 87 69 size 22x22 texture 28x28 anchor center layer 3 id c14_7 run TdCellClick(player, 14, 7) keep open

		# Пул звёзд уровней и специализаций 5А/5Б (до 32 башен)
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st1 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st2 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st3 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st4 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st5 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st6 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st7 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st8 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st9 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st10 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st11 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st12 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st13 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st14 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st15 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st16 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st17 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st18 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st19 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st20 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st21 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st22 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st23 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st24 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st25 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st26 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st27 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st28 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st29 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st30 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st31 hidden
		text "" at 0 0 anchor center shadow scale 0.8 layer 6 id st32 hidden

		# 11 слотов обычных врагов + 1 слот Босса + тонкие HP-бары
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e1 hidden
		bar "ehp1" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e2 hidden
		bar "ehp2" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e3 hidden
		bar "ehp3" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e4 hidden
		bar "ehp4" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e5 hidden
		bar "ehp5" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e6 hidden
		bar "ehp6" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e7 hidden
		bar "ehp7" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e8 hidden
		bar "ehp8" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e9 hidden
		bar "ehp9" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e10 hidden
		bar "ehp10" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_slime.png" at -221 47 size 20x20 texture 64x64 anchor center layer 7 id e11 hidden
		bar "ehp11" value 100 max 100 at -221 36 size 18x3 anchor center color #FF22C55E background #CC0F172A layer 8 hidden
		image "td:textures/gui/mob_boss.png" at -221 47 size 28x28 texture 64x64 anchor center layer 8 id e12 hidden
		bar "ehp12" value 100 max 100 at -221 31 size 26x4 anchor center color #FFEF4444 background #CC1A0A0A layer 9 hidden

		# 6 летающих HD прожектайлов
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# Модальное окно выбора специализации ✦5★ (Путь А или Путь Б) на 4-м уровне башни!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ ВЫБОР ЭВОЛЮЦИИ 5★ (570з) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Путь А" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Описание А" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Ветка А (570з)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Путь Б" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Описание Б" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Ветка Б (570з)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Отмена" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Строка статуса + Оверлей победы/поражения + кнопка Бесконечного режима!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&b🌀 Хроно-Нексус: &7наведите на порталы &bА &7и &6Б &7для маршрута | &b[T] Цель башни" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lБАЗА ПАЛА!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fНажми &eR &f(рестарт) или &eM &f(меню)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ БЕСКОНЕЧНЫЙ РЕЖИМ [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dПродолжить этот же матч дальше по волнам 1..∞%nl%&7со всеми вашими башнями для рекорда в Топе!"

		# Нижняя панель: 9 HD башен + Приоритет цели [T], Продать [X], Авто, Курсор, Рестарт, Меню
		box at 0 121 size 468x40 anchor center color #EE090E1A gradient #EE111827 border #FF1E293B radius 6 shadow blur layer 11
		box at -218 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -186 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -154 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -122 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -90 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -58 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -26 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 6 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at 38 121 size 28x32 anchor center color #CC162032 border #3338BDF8 radius 4 layer 11
		box at -218 106 size 26x2 anchor center color #FFFACC15 radius 1 id sel_bar hidden layer 13
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Эльфийская Баллиста &650з%nl%&8▪ &7Урон: &f15 &8| &7КД: &a0.4с &8| &7Дальн: &b78%nl%&6✦ 5А Шквал: &f2 цели сразу%nl%&b✦ 5Б Пронзатель: &fпробивает щит/уворот + урон быстрым"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Мортира «Вулкан» &695з%nl%&8▪ &7Урон: &f36 &c(Сплеш) &8| &7Дальн: &b74%nl%&6✦ 5А Напалм: &fмега-сплеш + мощный ожог%nl%&b✦ 5Б Кластер: &fx1.45 урона + контузия (стан)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Крио-Обелиск &685з%nl%&8▪ &7Аура: &f8 ур. &b(40% замедл. в радиусе 76)%nl%&6✦ 5А Стужа: &f55% замедл. + 18% заморозка%nl%&b✦ 5Б Хрупкий Лёд: &fвраги получают +30% урона от всех!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Аркан-Шпиль &6130з%nl%&8▪ &7Урон: &f32 &8| &7Дальн: &b106%nl%&6✦ 5А Убийца Боссов: &fx2.2 Боссам + 5% макс.HP%nl%&b✦ 5Б Сингулярность: &fсплеш + отброс мобов назад!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Плазмо-Тесла &6115з%nl%&8▪ &7Урон: &f20 &b(Цепь на 3 цели) &8| &7Дальн: &b86%nl%&6✦ 5А Цепной Шторм: &f6 целей + микро-стан%nl%&b✦ 5Б Сверхпроводник: &fx1.8 урон + сжигает щит и реген!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Рейлган «Сокол» &6150з%nl%&8▪ &7Урон: &f56 &c(Крит 25%) &8| &7Дальн: &b172%nl%&6✦ 5А Палач: &fкрит 45% x2.5 + Казнь <22% HP%nl%&b✦ 5Б Гаусс-Калибр: &f+35 дальн., x2.05 пробивной урон"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Чумной Реактор &6105з%nl%&8▪ &7Урон: &f12 + &aКислота (DOT) &8| &7Дальн: &b80%nl%&6✦ 5А Пандемия: &fзаражает всех врагов вокруг%nl%&b✦ 5Б Био-Взрыв: &fx1.5 яд + взрыв туши при смерти!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Монетный Двор &6140з%nl%&8▪ &7Доход: &6+28/+50/+80/+120з &7за волну%nl%&6✦ 5А Золотой Дворец: &f+185з и +1 HP базе%nl%&b✦ 5Б Центробанк: &f+130з + 12% вклада (до +290з!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] Боевой Маяк (Баффер) &6125з%nl%&8▪ &7Бафф-аура: &d+18..42% урона &7башням в радиусе 68%nl%&6✦ 5А Знамя Империи: &f+55% урон, ускор. стрельбы и +25з%nl%&b✦ 5Б Радар Наведения: &f+38% урон, +22% дальн., меткость!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aСтарт/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aСтарт волны / Скорость x1↔x2 &8[Space]"
		toggle "Авто" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aАвто-старт волн"
		toggle "Курсор" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bИконка выбранной башни у курсора &8[C]"
		button "&bЦель" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bРежим смены приоритета цели &8[T]%nl%&7Первый → Макс.HP → Слабый → Быстрый%nl%&8(На башне 5★ также работает прямой ЛКМ!)"
		button "&cПродать" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cПродать башню за 70% &8[X]"
		button "Заново" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eРестарт карты &8[R]"
		button "Меню" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eВыбор карты, Топ и База знаний &8[M]"

		# Привязанная к курсору иконка текущего инструмента
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

# ==========================================================
#  УПРАВЛЕНИЕ, ПРИОРИТЕТЫ ЦЕЛЕЙ [T] И РАЗВИЛКА ЭВОЛЮЦИЙ 5А / 5Б
# ==========================================================

function TdCloseEvo(p: player):
	set {-td-evo-tid::%p%} to 0
	hide screen element "evo_bg" from p
	hide screen element "evo_hdr" from p
	hide screen element "evo_box_a" from p
	hide screen element "evo_box_b" from p
	hide screen element "evo_tit_a" from p
	hide screen element "evo_dsc_a" from p
	hide screen element "evo_btn_a" from p
	hide screen element "evo_tit_b" from p
	hide screen element "evo_dsc_b" from p
	hide screen element "evo_btn_b" from p
	hide screen element "evo_close" from p

function TdOpenEvoPopup(p: player, tid: number, tt: number):
	set {-td-evo-tid::%p%} to tid
	TdLoadEvoMeta(tt)
	set text of screen element "evo_hdr" for p to "&6&l✦ ВЫБЕРИТЕ СПЕЦИАЛИЗАЦИЮ 5★ (570з) ✦"
	set text of screen element "evo_tit_a" for p to "&6&l✦ %{-ea-name}%"
	set text of screen element "evo_dsc_a" for p to {-ea-desc}
	set text of screen element "evo_tit_b" for p to "&b&l✦ %{-eb-name}%"
	set text of screen element "evo_dsc_b" for p to {-eb-desc}
	show screen element "evo_bg" to p
	show screen element "evo_hdr" to p
	show screen element "evo_box_a" to p
	show screen element "evo_box_b" to p
	show screen element "evo_tit_a" to p
	show screen element "evo_dsc_a" to p
	show screen element "evo_btn_a" to p
	show screen element "evo_tit_b" to p
	show screen element "evo_dsc_b" to p
	show screen element "evo_btn_b" to p
	show screen element "evo_close" to p
	play sound block.enchantment_table.use to p with volume 0.5 pitch 1.35

function TdConfirmEvo(p: player, branch: number):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1 or {-td-over::%{-g}%} is 1:
		TdCloseEvo(p)
		stop
	set {-tid} to {-td-evo-tid::%p%}
	if {-tid} is not set or {-tid} <= 0:
		TdCloseEvo(p)
		stop
	if {-td-ta::%{-g}%::%{-tid}%} is not 1 or {-td-tl::%{-g}%::%{-tid}%} is not 4:
		TdCloseEvo(p)
		set text of screen element "status_txt" for p to "&eЭта башня уже была улучшена или продана!"
		stop
	if {-td-gold::%p%} < 570:
		set text of screen element "status_txt" for p to "&cНужно &6570з &cдля эволюции ✦5★!"
		play sound entity.villager.no to p with volume 0.5 pitch 1.0
		stop
	remove 570 from {-td-gold::%p%}
	add 570 to {-td-tcost::%{-g}%::%{-tid}%}
	set {-td-tl::%{-g}%::%{-tid}%} to 5
	set {-td-tevo::%{-g}%::%{-tid}%} to branch
	set {-tt} to {-td-tt::%{-g}%::%{-tid}%}
	set {-tx} to {-td-tx::%{-g}%::%{-tid}%}
	set {-ty} to {-td-ty::%{-g}%::%{-tid}%}
	TdCloseEvo(p)
	TdLoadEvoMeta({-tt})
	set {-ename} to {-ea-name}
	set {-ecol} to "#FACC15"
	if branch is 2:
		set {-ename} to {-eb-name}
		set {-ecol} to "#38BDF8"
	TdRecalcBuffs({-g})
	gui float "&l✦ %{-ename}%!" at {-tx} {-ty} color {-ecol} for 26 ticks to {-td-online::%{-g}%::*}
	gui particle "gold" count 18 at {-tx} {-ty} spread 38 to {-td-online::%{-g}%::*}
	TdLog({-g}, "&6✦ %p%: &e%{-ename}%")
	TdSyncSound({-g}, "ui.toast.challenge_complete", 0.75, 1.25)
	TdSyncGoldScore({-g})

function TdClearTool(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	TdCloseEvo(p)
	set {-td-tool::%p%} to 0
	set {-td-sell::%p%} to 0
	set {-td-prio-m::%p%} to 0
	hide screen element "cursor_icon" from p
	hide screen element "sel_bar" from p
	TdShowRange(p, 0, 0, 0, 0)
	set text of screen element "btn_prio" for p to "&bЦель"
	set text of screen element "lbl1" for p to "&7[1]50"
	set text of screen element "lbl2" for p to "&7[2]95"
	set text of screen element "lbl3" for p to "&7[3]85"
	set text of screen element "lbl4" for p to "&7[4]130"
	set text of screen element "lbl5" for p to "&7[5]115"
	set text of screen element "lbl6" for p to "&7[6]150"
	set text of screen element "lbl7" for p to "&7[7]105"
	set text of screen element "lbl8" for p to "&7[8]140"
	set text of screen element "lbl9" for p to "&7[9]125"

function TdSelectTool(p: player, tool: number):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	TdCloseEvo(p)
	set {-td-tool::%p%} to tool
	set {-td-sell::%p%} to 0
	set {-td-prio-m::%p%} to 0
	set text of screen element "btn_prio" for p to "&bЦель"
	set text of screen element "lbl1" for p to "&7[1]50"
	set text of screen element "lbl2" for p to "&7[2]95"
	set text of screen element "lbl3" for p to "&7[3]85"
	set text of screen element "lbl4" for p to "&7[4]130"
	set text of screen element "lbl5" for p to "&7[5]115"
	set text of screen element "lbl6" for p to "&7[6]150"
	set text of screen element "lbl7" for p to "&7[7]105"
	set text of screen element "lbl8" for p to "&7[8]140"
	set text of screen element "lbl9" for p to "&7[9]125"
	set {-sx} to -218 + (tool - 1) * 32
	show screen element "sel_bar" to p
	animate screen "sel_bar" for p to {-sx} 106 in 3 ticks
	set {-ctex} to "td:textures/gui/tower_archer.png"
	if tool is 1:
		set text of screen element "lbl1" for p to "&e[1]50"
		set text of screen element "status_txt" for p to "&e[1] Баллиста (50з) &8| &65А: &fШквал (2 цели) &8| &b5Б: &fПронзатель щитов"
	else if tool is 2:
		set {-ctex} to "td:textures/gui/tower_cannon.png"
		set text of screen element "lbl2" for p to "&6[2]95"
		set text of screen element "status_txt" for p to "&6[2] Мортира (95з) &8| &65А: &fНапалм (ожог) &8| &b5Б: &fКластер (стан)"
	else if tool is 3:
		set {-ctex} to "td:textures/gui/tower_frost.png"
		set text of screen element "lbl3" for p to "&b[3]85"
		set text of screen element "status_txt" for p to "&b[3] Крио-Обелиск (85з) &8| &65А: &fСтужа (фриз) &8| &b5Б: &fХрупкий Лёд (+30%% урон)"
	else if tool is 4:
		set {-ctex} to "td:textures/gui/tower_mage.png"
		set text of screen element "lbl4" for p to "&d[4]130"
		set text of screen element "status_txt" for p to "&d[4] Аркан-Шпиль (130з) &8| &65А: &fУбийца Боссов &8| &b5Б: &fСингулярность (отброс)"
	else if tool is 5:
		set {-ctex} to "td:textures/gui/tower_tesla.png"
		set text of screen element "lbl5" for p to "&b[5]115"
		set text of screen element "status_txt" for p to "&b[5] Плазмо-Тесла (115з) &8| &65А: &fШторм (6 целей) &8| &b5Б: &fЛомает щит и реген"
	else if tool is 6:
		set {-ctex} to "td:textures/gui/tower_sniper.png"
		set text of screen element "lbl6" for p to "&c[6]150"
		set text of screen element "status_txt" for p to "&c[6] Рейлган (150з) &8| &65А: &fПалач (<22%% HP) &8| &b5Б: &fГаусс (+35 дальн.)"
	else if tool is 7:
		set {-ctex} to "td:textures/gui/tower_poison.png"
		set text of screen element "lbl7" for p to "&a[7]105"
		set text of screen element "status_txt" for p to "&a[7] Чумной Реактор (105з) &8| &65А: &fПандемия &8| &b5Б: &fВзрыв туши"
	else if tool is 8:
		set {-ctex} to "td:textures/gui/tower_farm.png"
		set text of screen element "lbl8" for p to "&6[8]140"
		set text of screen element "status_txt" for p to "&6[8] Монетный Двор (140з) &8| &65А: &f+185з и +1 HP &8| &b5Б: &f+130з + 12%% вклада"
	else if tool is 9:
		set {-ctex} to "td:textures/gui/tower_buffer.png"
		set text of screen element "lbl9" for p to "&d[9]125"
		set text of screen element "status_txt" for p to "&d[9] Боевой Маяк (125з) &8| &65А: &f+55%% урон, скор. &8| &b5Б: &f+38%% урон, дальн., меткость"
	set image of screen element "cursor_icon" for p to {-ctex}
	if {-td-cur-on::%p%} is not 0:
		show screen element "cursor_icon" to p
	play sound ui.button.click to p with volume 0.4 pitch 1.3

function TdTogglePrioMode(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	TdCloseEvo(p)
	if {-td-prio-m::%p%} is 1:
		TdClearTool(p)
		set text of screen element "status_txt" for p to "&7Режим смены цели выключен"
	else:
		set {-td-prio-m::%p%} to 1
		set {-td-sell::%p%} to 0
		set {-td-tool::%p%} to 0
		hide screen element "sel_bar" from p
		TdShowRange(p, 0, 0, 0, 0)
		set text of screen element "btn_prio" for p to "&e&lЦель*"
		set image of screen element "cursor_icon" for p to "td:textures/gui/proj_sniper.png"
		if {-td-cur-on::%p%} is not 0:
			show screen element "cursor_icon" to p
		set text of screen element "status_txt" for p to "&b&l🎯 РЕЖИМ ПРИОРИТЕТА ЦЕЛИ &7— кликайте по башням: &aПервый &7→ &cМакс.HP &7→ &eСлабый &7→ &bБыстрый &8[T]"
		play sound ui.button.click to p with volume 0.4 pitch 1.5

function TdCycleTowerPrio(g: player, p: player, tid: number):
	set {-tt} to {-td-tt::%g%::%tid%}
	if {-tt} is 3 or {-tt} >= 8:
		set text of screen element "status_txt" for p to "&7У этой башни аура/экономика — выбор одиночной цели не требуется!"
		play sound entity.villager.no to p with volume 0.35 pitch 1.2
		stop
	set {-pr} to {-td-tprio::%g%::%tid%}
	if {-pr} is not set or {-pr} <= 0:
		set {-pr} to 1
	add 1 to {-pr}
	if {-pr} > 4:
		set {-pr} to 1
	set {-td-tprio::%g%::%tid%} to {-pr}
	TdGetPrioName({-pr})
	set {-pname} to {-td-tmp-pname}
	set {-tx} to {-td-tx::%g%::%tid%}
	set {-ty} to {-td-ty::%g%::%tid%}
	TdSyncTowerVisual(g, tid)
	gui float "&b🎯 %{-pname}%" at {-tx} {-ty} color "#38BDF8" for 14 ticks to p
	set text of screen element "status_txt" for p to "&b🎯 Приоритет башни изменён на: %{-pname}% &8(Первый / Макс.HP / Слабый / Быстрый)"
	play sound block.note_block.bit to p with volume 0.45 pitch 1.45

function TdToggleSell(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	TdCloseEvo(p)
	if {-td-sell::%p%} is 1:
		TdClearTool(p)
	else:
		set {-td-sell::%p%} to 1
		set {-td-prio-m::%p%} to 0
		set {-td-tool::%p%} to 0
		set text of screen element "btn_prio" for p to "&bЦель"
		hide screen element "sel_bar" from p
		TdShowRange(p, 0, 0, 0, 0)
		set image of screen element "cursor_icon" for p to "td:textures/gui/icon_sell.png"
		if {-td-cur-on::%p%} is not 0:
			show screen element "cursor_icon" to p
		set text of screen element "status_txt" for p to "&c&lРЕЖИМ ПРОДАЖИ &7— клик по своей башне вернёт 70%% золота (X — отмена)"
		play sound ui.button.click to p with volume 0.4 pitch 0.9

function TdWaveOrSpeed(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1 or {-td-over::%{-g}%} is 1:
		stop
	if {-td-in-wave::%{-g}%} is 1:
		if {-td-speed::%{-g}%} is 1:
			set {-td-speed::%{-g}%} to 2
			TdLog({-g}, "&b⏩ Скорость: x2")
		else:
			set {-td-speed::%{-g}%} to 1
			TdLog({-g}, "&7▶ Скорость: x1")
		TdSyncSound({-g}, "ui.button.click", 0.4, 1.5)
		TdSyncHud({-g})
		stop
	TdNextWave({-g})

function TdTowerRange(g: player, tt: number, lvl: number, evo: number, rngMul: number):
	set {-r} to 78
	if tt is 2:
		set {-r} to 74
	else if tt is 3:
		set {-r} to 76
	else if tt is 4:
		set {-r} to 106
	else if tt is 5:
		set {-r} to 86
	else if tt is 6:
		set {-r} to 172
	else if tt is 7:
		set {-r} to 80
	else if tt is 8:
		set {-r} to 0
	else if tt is 9:
		set {-r} to 68
	if {-r} > 0:
		set {-r} to {-r} + (lvl - 1) * 7
		if lvl >= 5:
			add 11 to {-r}
			if tt is 6 and evo is 2:
				add 35 to {-r}
			else if tt is 9 and evo is 2:
				add 14 to {-r}
		if rngMul > 1.01:
			set {-r} to round({-r} * rngMul)
		if {-td-map::%g%} is 3:
			set {-r} to round({-r} * 1.12)
		else if {-td-map::%g%} is 6:
			set {-r} to round({-r} * 1.08)
	set {-td-tmp-rng} to {-r}

function TdCellClick(p: player, col: integer, row: integer):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1 or {-td-over::%{-g}%} is 1:
		stop
	TdCloseEvo(p)
	if {-td-blk::%{-g}%::%col%_%row%} is 1:
		set text of screen element "status_txt" for p to "&cЗдесь опасная зона (топь / разлом) — строить нельзя!"
		play sound entity.villager.no to p with volume 0.4 pitch 0.9
		stop
	set {-tid} to {-td-grid::%{-g}%::%col%_%row%}
	if {-tid} is not set:
		set {-tid} to 0

	# Режим смены приоритета цели [T]
	if {-td-prio-m::%p%} is 1:
		if {-tid} is 0:
			set text of screen element "status_txt" for p to "&7Кликните по построенной боевой башне для смены цели (T — выход)"
			stop
		TdCycleTowerPrio({-g}, p, {-tid})
		stop

	# Продажа [X]
	if {-td-sell::%p%} is 1:
		if {-tid} is 0:
			set text of screen element "status_txt" for p to "&7Клетка пуста"
			stop
		set {-own} to {-td-towner::%{-g}%::%{-tid}%}
		if {-own} is not %p% and %p% is not {-g}:
			set text of screen element "status_txt" for p to "&cЭто башня игрока &f%{-own}%&c!"
			stop
		set {-tx} to {-td-tx::%{-g}%::%{-tid}%}
		set {-ty} to {-td-ty::%{-g}%::%{-tid}%}
		set {-ref} to round({-td-tcost::%{-g}%::%{-tid}%} * 0.7)
		add {-ref} to {-td-gold::%p%}
		set {-td-ta::%{-g}%::%{-tid}%} to 0
		set {-td-tt::%{-g}%::%{-tid}%} to 0
		set {-td-tl::%{-g}%::%{-tid}%} to 0
		set {-td-tevo::%{-g}%::%{-tid}%} to 0
		set {-td-tprio::%{-g}%::%{-tid}%} to 1
		set {-td-tcost::%{-g}%::%{-tid}%} to 0
		set {-td-towner::%{-g}%::%{-tid}%} to ""
		set {-td-grid::%{-g}%::%col%_%row%} to 0
		set {-td-sell::%p%} to 0
		TdClearTool(p)
		TdSyncCell({-g}, col, row, {-tx}, {-ty}, "td:textures/gui/tile_build.png", "", 0, "#38BDF8")
		TdSyncHide({-g}, "st%{-tid}%")
		TdRecalcBuffs({-g})
		gui float "&6+%{-ref}%з" at {-tx} {-ty} color "#FACC15" for 16 ticks to {-td-online::%{-g}%::*}
		gui particle "gold" count 8 at {-tx} {-ty} spread 22 to {-td-online::%{-g}%::*}
		TdLog({-g}, "&c✖ %p% &7(+%{-ref}%з)")
		TdSyncSound({-g}, "entity.experience_orb.pickup", 0.6, 0.9)
		TdSyncGoldScore({-g})
		stop

	# Клик по построенной башне -> апгрейд (1..3), окно выбора ветки 5★ (на 4-м ур.) или смена цели (на 5★)!
	if {-tid} > 0:
		TdShowRange(p, 0, 0, 0, 0)
		set {-lvl} to {-td-tl::%{-g}%::%{-tid}%}
		set {-tt} to {-td-tt::%{-g}%::%{-tid}%}
		set {-tevo} to {-td-tevo::%{-g}%::%{-tid}%}
		set {-own} to {-td-towner::%{-g}%::%{-tid}%}
		set {-tx} to {-td-tx::%{-g}%::%{-tid}%}
		set {-ty} to {-td-ty::%{-g}%::%{-tid}%}

		if {-lvl} >= 5:
			if {-tt} < 8 and {-tt} is not 3:
				TdCycleTowerPrio({-g}, p, {-tid})
			else:
				TdTowerRange({-g}, {-tt}, {-lvl}, {-tevo}, {-td-trngb::%{-g}%::%{-tid}%})
				set text of screen element "status_txt" for p to "&6&l✦5★ MAX &8| &7Владелец: &f%{-own}% &8| &7Радиус: &b%{-td-tmp-rng}%"
			stop

		# На 4-м уровне открываем интерактивное окно выбора специализации ✦5А / ✦5Б!
		if {-lvl} is 4:
			TdOpenEvoPopup(p, {-tid}, {-tt})
			stop

		set {-up} to 95
		if {-lvl} is 2:
			set {-up} to 210
		else if {-lvl} is 3:
			set {-up} to 360
		if {-td-gold::%p%} < {-up}:
			set {-nl} to {-lvl} + 1
			set text of screen element "status_txt" for p to "&cНужно &6%{-up}%з &cдля улучшения до ур.%{-nl}%!"
			play sound entity.villager.no to p with volume 0.5 pitch 1.0
			stop
		remove {-up} from {-td-gold::%p%}
		add {-up} to {-td-tcost::%{-g}%::%{-tid}%}
		add 1 to {-td-tl::%{-g}%::%{-tid}%}
		set {-nl} to {-td-tl::%{-g}%::%{-tid}%}
		TdRecalcBuffs({-g})
		gui particle "magic" count 10 at {-tx} {-ty} color "#38BDF8" spread 24 to {-td-online::%{-g}%::*}
		TdLog({-g}, "&b⬆ %p% &f→ Ур.%{-nl}%")
		TdSyncSound({-g}, "entity.player.levelup", 0.5, 1.45)
		if {-nl} is 4:
			set text of screen element "status_txt" for p to "&6★ Уровень 4 достигнут! &eКликните ещё раз для выбора ветки ✦5А или ✦5Б!"
		TdSyncGoldScore({-g})
		stop

	# Постройка новой башни (до 32 на карте)
	set {-tool} to {-td-tool::%p%}
	if {-tool} is not set or {-tool} <= 0:
		TdClearTool(p)
		set text of screen element "status_txt" for p to "&7Выберите башню &e1..9 &7внизу или нажмите &b[T] &7для настройки целей!"
		stop
	set {-slot} to 0
	loop 32 times:
		set {-k} to %loop-number%
		if {-td-ta::%{-g}%::%{-k}%} is 0 and {-slot} is 0:
			set {-slot} to {-k}
	if {-slot} is 0:
		set text of screen element "status_txt" for p to "&cЛимит 32 башни! Прокачивайте построенные до ✦5★"
		stop

	set {-cost} to 50
	set {-sn} to "Баллиста"
	if {-tool} is 2:
		set {-cost} to 95
		set {-sn} to "Мортира"
	else if {-tool} is 3:
		set {-cost} to 85
		set {-sn} to "Обелиск"
	else if {-tool} is 4:
		set {-cost} to 130
		set {-sn} to "Аркан"
	else if {-tool} is 5:
		set {-cost} to 115
		set {-sn} to "Тесла"
	else if {-tool} is 6:
		set {-cost} to 150
		set {-sn} to "Рейлган"
	else if {-tool} is 7:
		set {-cost} to 105
		set {-sn} to "Реактор"
	else if {-tool} is 8:
		set {-cost} to 140
		set {-sn} to "Банк"
	else if {-tool} is 9:
		set {-cost} to 125
		set {-sn} to "Маяк"

	if {-td-gold::%p%} < {-cost}:
		TdShowRange(p, 0, 0, 0, 0)
		set text of screen element "status_txt" for p to "&cНе хватает золота! Нужно &6%{-cost}%з"
		play sound entity.villager.no to p with volume 0.5 pitch 1.0
		stop

	remove {-cost} from {-td-gold::%p%}
	set {-cx} to -221 + col * 22
	set {-cy} to -85 + row * 22
	set {-td-ta::%{-g}%::%{-slot}%} to 1
	set {-td-tt::%{-g}%::%{-slot}%} to {-tool}
	set {-td-tl::%{-g}%::%{-slot}%} to 1
	set {-td-tevo::%{-g}%::%{-slot}%} to 0
	set {-td-tprio::%{-g}%::%{-slot}%} to 1
	set {-td-tcd::%{-g}%::%{-slot}%} to 0
	set {-td-tcost::%{-g}%::%{-slot}%} to {-cost}
	set {-td-tbuff::%{-g}%::%{-slot}%} to 1.0
	set {-td-trngb::%{-g}%::%{-slot}%} to 1.0
	set {-td-tfast::%{-g}%::%{-slot}%} to 0
	set {-td-ttrue::%{-g}%::%{-slot}%} to 0
	set {-td-towner::%{-g}%::%{-slot}%} to %p%
	set {-td-tcol::%{-g}%::%{-slot}%} to col
	set {-td-trow::%{-g}%::%{-slot}%} to row
	set {-td-tx::%{-g}%::%{-slot}%} to {-cx}
	set {-td-ty::%{-g}%::%{-slot}%} to {-cy}
	set {-td-grid::%{-g}%::%col%_%row%} to {-slot}
	if {-slot} > {-td-tmax::%{-g}%}:
		set {-td-tmax::%{-g}%} to {-slot}

	TdRecalcBuffs({-g})
	TdClearTool(p)
	gui particle "spark" count 8 at {-cx} {-cy} color "#38BDF8" spread 20 to {-td-online::%{-g}%::*}
	TdLog({-g}, "&a+ %p%: &f%{-sn}%")
	TdSyncSound({-g}, "block.anvil.use", 0.35, 1.5)
	TdSyncGoldScore({-g})

# ==========================================================
#  ВОЛНЫ, СПАВН И БЕСКОНЕЧНЫЙ РЕЖИМ (ENDLESS ∞)
# ==========================================================

function TdNextWave(g: player):
	if {-td-endless::%g%} is not 1 and {-td-wave::%g%} >= {-td-maxw::%g%}:
		stop
	add 1 to {-td-wave::%g%}
	set {-w} to {-td-wave::%g%}
	set {-mw} to {-td-maxw::%g%}
	set {-td-in-wave::%g%} to 1
	set {-td-auto-cd::%g%} to 0
	set {-td-spawn-cd::%g%} to 1
	set {-td-spawn-boss::%g%} to 0

	set {-pcnt} to size of {-td-team::%g%::*}
	set {-cnt} to 5 + round({-w} * 0.65) + ({-pcnt} - 1) * 2
	if {-w} > 30:
		add round(({-w} - 30) * 0.45) to {-cnt}
	if {-cnt} > 42:
		set {-cnt} to 42
	set {-td-to-spawn::%g%} to {-cnt}

	set {-rem5} to {-w} % 5
	if {-rem5} is 0:
		set {-bkind} to round({-w} / 5)
		set {-bk3} to {-bkind} % 3
		set {-bk2} to {-bkind} % 2
		set {-td-spawn-boss::%g%} to {-bkind}
		if {-td-endless::%g%} is not 1 and {-w} is {-mw}:
			TdLog(g, "&4☠ БОСС: Владыка Края!")
			TdSyncSound(g, "entity.wither.spawn", 0.55, 0.85)
		else if {-bk3} is 0:
			TdLog(g, "&4☠ БОСС: Владыка Края!")
			TdSyncSound(g, "entity.wither.spawn", 0.55, 0.85)
		else if {-bkind} >= 3 and {-bk2} is 1:
			TdLog(g, "&b☠ БОСС: Император Стужи!")
			TdSyncSound(g, "entity.ender_dragon.growl", 0.55, 0.9)
		else:
			TdLog(g, "&c☠ БОСС: Архидемон!")
			TdSyncSound(g, "entity.ender_dragon.growl", 0.5, 1.1)
	else:
		if {-td-endless::%g%} is 1:
			TdLog(g, "&d⚔ Волна %{-w}%/∞")
		else:
			TdLog(g, "&e⚔ Волна %{-w}%/%{-mw}%")
		TdSyncSound(g, "entity.experience_orb.pickup", 0.5, 1.25)
	TdSyncHud(g)

# ==========================================================
#  ОСНОВНОЙ ТИК ИГРЫ
# ==========================================================

function TdTick(g: player):
	if {-td-over::%g%} is 1:
		stop

	if {-td-in-wave::%g%} is 0:
		if {-td-auto::%g%} is 1 and {-td-wave::%g%} > 0:
			if {-td-endless::%g%} is 1 or {-td-wave::%g%} < {-td-maxw::%g%}:
				add 1 to {-td-auto-cd::%g%}
				if {-td-auto-cd::%g%} >= 8:
					TdNextWave(g)
		stop

	set {-anim} to 4
	if {-td-speed::%g%} is 2:
		set {-anim} to 2
	if {-td-tp-scd::%g%} > 0:
		remove 1 from {-td-tp-scd::%g%}

	# 1. Спавн врагов
	if {-td-to-spawn::%g%} > 0 or {-td-spawn-boss::%g%} > 0:
		remove 1 from {-td-spawn-cd::%g%}
		if {-td-spawn-cd::%g%} <= 0:
			TdSpawnNext(g)

	# 2. Враги: регенерация, хрупкость льда, горение, яд, движение и телепорты
	set {-boss-alive} to 0
	loop 12 times:
		set {-ei} to %loop-number%
		if {-td-ea::%g%::%{-ei}%} is 1:
			if {-td-ebrittle::%g%::%{-ei}%} > 0:
				remove 1 from {-td-ebrittle::%g%::%{-ei}%}
			if {-td-eregen::%g%::%{-ei}%} > 0:
				if {-td-ehp::%g%::%{-ei}%} < {-td-emhp::%g%::%{-ei}%}:
					add {-td-eregen::%g%::%{-ei}%} to {-td-ehp::%g%::%{-ei}%}
					if {-td-ehp::%g%::%{-ei}%} > {-td-emhp::%g%::%{-ei}%}:
						set {-td-ehp::%g%::%{-ei}%} to {-td-emhp::%g%::%{-ei}%}
					TdSyncBar(g, "ehp%{-ei}%", {-td-ehp::%g%::%{-ei}%}, 0)
			if {-td-eburn::%g%::%{-ei}%} > 0:
				remove 1 from {-td-eburn::%g%::%{-ei}%}
				TdDamageEnemy(g, {-ei}, {-td-eburn-d::%g%::%{-ei}%}, 0, 0, 1, 0)
			if {-td-ea::%g%::%{-ei}%} is 1 and {-td-epoison::%g%::%{-ei}%} > 0:
				remove 1 from {-td-epoison::%g%::%{-ei}%}
				TdDamageEnemy(g, {-ei}, {-td-epoison-d::%g%::%{-ei}%}, 0, 0, 1, 0)
			if {-td-ea::%g%::%{-ei}%} is 1:
				TdMoveEnemy(g, {-ei}, {-anim})
			if {-td-ea::%g%::%{-ei}%} is 1 and {-td-eboss::%g%::%{-ei}%} is 1:
				set {-boss-alive} to 1
				TdSyncBossBar(g, {-td-ehp::%g%::%{-ei}%}, 0)
	if {-boss-alive} is 0 and {-td-boss-vis::%g%} is 1:
		set {-td-boss-vis::%g%} to 0
		TdSyncHide(g, "boss_bar")

	# 3. Полёт прожектайлов
	if {-td-prcnt::%g%} > 0:
		TdMoveProjectiles(g, {-anim})

	# 4. Стрельба всех башен (кроме Банка #8 и Маяка #9)
	set {-tmax} to {-td-tmax::%g%}
	if {-tmax} > 0:
		loop {-tmax} times:
			set {-ti} to %loop-number%
			if {-td-ta::%g%::%{-ti}%} is 1 and {-td-tt::%g%::%{-ti}%} < 8:
				if {-td-tcd::%g%::%{-ti}%} > 0:
					remove 1 from {-td-tcd::%g%::%{-ti}%}
				else:
					TdTowerTick(g, {-ti})

	# 5. Завершение волны + доход от Банков (5А Дворец / 5Б Центробанк) и 5А Маяков + Радар!
	if {-td-to-spawn::%g%} <= 0 and {-td-spawn-boss::%g%} <= 0:
		set {-rem} to 0
		loop 12 times:
			set {-k} to %loop-number%
			if {-td-ea::%g%::%{-k}%} is 1:
				add 1 to {-rem}
		if {-rem} is 0:
			set {-td-in-wave::%g%} to 0
			set {-td-auto-cd::%g%} to 0
			TdClearProjectiles(g)
			set {-bonus} to 18 + {-td-wave::%g%} * 6
			loop {-td-team::%g%::*}:
				set {-tp} to %loop-value%
				add {-bonus} to {-td-gold::%{-tp}%}
			set {-bank-tot} to 0
			if {-tmax} > 0:
				loop {-tmax} times:
					set {-bi} to %loop-number%
					if {-td-ta::%g%::%{-bi}%} is 1:
						if {-td-tt::%g%::%{-bi}%} is 8:
							set {-bl} to {-td-tl::%g%::%{-bi}%}
							set {-bevo} to {-td-tevo::%g%::%{-bi}%}
							set {-bo} to {-td-towner::%g%::%{-bi}%}
							set {-inc} to 28
							if {-bl} is 2:
								set {-inc} to 50
							else if {-bl} is 3:
								set {-inc} to 80
							else if {-bl} is 4:
								set {-inc} to 120
							else if {-bl} >= 5:
								if {-bevo} is 2:
									set {-div} to round({-td-gold::%{-bo}%} * 0.12)
									if {-div} > 160:
										set {-div} to 160
									set {-inc} to 130 + {-div}
								else:
									set {-inc} to 185
									add 1 to {-td-hp::%g%}
							add {-inc} to {-td-gold::%{-bo}%}
							add {-inc} to {-bank-tot}
						else if {-td-tt::%g%::%{-bi}%} is 9 and {-td-tl::%g%::%{-bi}%} >= 5 and {-td-tevo::%g%::%{-bi}%} is not 2:
							set {-bo} to {-td-towner::%g%::%{-bi}%}
							add 25 to {-td-gold::%{-bo}%}
							add 25 to {-bank-tot}
			set {-sc-add} to 100 + {-td-wave::%g%} * 15
			if {-td-endless::%g%} is 1:
				set {-sc-add} to round({-sc-add} * 1.25)
			if {-td-map::%g%} is 5:
				set {-sc-add} to round({-sc-add} * 1.5)
			else if {-td-map::%g%} is 6:
				set {-sc-add} to round({-sc-add} * 1.4)
			add {-sc-add} to {-td-score::%g%}
			TdSyncHud(g)
			if {-td-endless::%g%} is not 1 and {-td-wave::%g%} >= {-td-maxw::%g%}:
				TdWin(g)
			else:
				if {-bank-tot} > 0:
					gui float "&6+%{-bank-tot}%з Казна!" at -56 -30 color "#FACC15" for 24 ticks to {-td-online::%g%::*}
					TdLog(g, "&6💰 Казна: +%{-bank-tot}%з")
				TdLog(g, "&a✔ Волна %{-td-wave::%g%}% (+%{-bonus}%з)")
				TdCalcNextWaveRadar(g)
				TdSyncStatus(g, {-r-hint})
				TdSyncSound(g, "entity.player.levelup", 0.5, 1.25)
				if {-td-endless::%g%} is 1:
					set {-cw} to {-td-wave::%g%}
					set {-cw5} to {-cw} % 5
					if {-cw5} is 0:
						TdSaveScore(g)

function TdSpawnNext(g: player):
	set {-w} to {-td-wave::%g%}
	set {-d} to {-td-diff::%g%}
	set {-m} to {-td-map::%g%}
	set {-dmul} to 1.0
	if {-d} is 1:
		set {-dmul} to 0.85
	else if {-d} is 3:
		set {-dmul} to 1.25
	else if {-d} is 4:
		set {-dmul} to 1.15
	# Дополнительный скейлинг угрозы в Бесконечном режиме после 25-й волны!
	if {-w} > 25:
		set {-extraW} to {-w} - 25
		set {-dmul} to {-dmul} * (1.0 + {-extraW} * 0.09)
	if {-m} is 4:
		set {-dmul} to {-dmul} * 1.15
	else if {-m} is 5:
		set {-dmul} to {-dmul} * 1.2
	else if {-m} is 6:
		set {-dmul} to {-dmul} * 1.12
	set {-pcnt} to size of {-td-team::%g%::*}
	if {-pcnt} is 2:
		set {-dmul} to {-dmul} * 1.45
	else if {-pcnt} is 3:
		set {-dmul} to {-dmul} * 1.95
	else if {-pcnt} >= 4:
		set {-dmul} to {-dmul} * 2.5

	set {-sx} to {-td-wpx::%g%::1}
	set {-sy} to {-td-wpy::%g%::1}

	if {-td-to-spawn::%g%} > 0:
		set {-slot} to 0
		loop 11 times:
			set {-k} to %loop-number%
			if {-td-ea::%g%::%{-k}%} is 0 and {-slot} is 0:
				set {-slot} to {-k}
		if {-slot} is 0:
			set {-td-spawn-cd::%g%} to 1
			stop
		remove 1 from {-td-to-spawn::%g%}

		set {-hp} to round((35 + {-w} * 25 + {-w} * {-w} * 2.6) * {-dmul})
		set {-spd} to 6.4 + {-w} * 0.14
		if {-spd} > 12.2:
			set {-spd} to 12.2
		if {-m} is 2:
			set {-spd} to {-spd} * 1.08
		else if {-m} is 5:
			set {-spd} to {-spd} * 1.15
		set {-rew} to 10 + round({-w} * 0.65)
		if {-m} is 4:
			set {-rew} to round({-rew} * 1.2)
		set {-cd} to 4 - floor({-w} / 10)
		if {-cd} < 2:
			set {-cd} to 2
		set {-tex} to "td:textures/gui/mob_slime.png"
		set {-reg} to 0
		set {-imm} to 0
		set {-bdmg} to 1
		set {-dodge} to 0
		set {-shield} to 0

		set {-m13} to {-w} % 13
		if {-m13} is 2:
			set {-tex} to "td:textures/gui/mob_goblin.png"
			set {-hp} to round({-hp} * 0.72)
			set {-spd} to {-spd} + 2.6
			set {-cd} to 2
		else if {-m13} is 3:
			set {-tex} to "td:textures/gui/mob_orc.png"
			set {-hp} to round({-hp} * 1.18)
		else if {-m13} is 4:
			set {-tex} to "td:textures/gui/mob_spider.png"
			set {-hp} to round({-hp} * 0.82)
			set {-spd} to {-spd} + 2.2
			set {-cd} to 2
		else if {-m13} is 5:
			set {-tex} to "td:textures/gui/mob_knight.png"
			set {-hp} to round({-hp} * 1.38)
			set {-spd} to {-spd} - 0.6
		else if {-m13} is 6:
			set {-tex} to "td:textures/gui/mob_ghost.png"
			set {-hp} to round({-hp} * 0.88)
			set {-spd} to {-spd} + 1.9
		else if {-m13} is 7:
			set {-tex} to "td:textures/gui/mob_necromancer.png"
			set {-hp} to round({-hp} * 1.12)
			set {-reg} to round({-hp} * 0.035)
			add 4 to {-rew}
		else if {-m13} is 8:
			set {-tex} to "td:textures/gui/mob_blaze.png"
			set {-hp} to round({-hp} * 1.08)
			set {-spd} to {-spd} + 1.1
			set {-imm} to 1
			add 4 to {-rew}
		else if {-m13} is 9:
			set {-tex} to "td:textures/gui/mob_assassin.png"
			set {-hp} to round({-hp} * 0.85)
			set {-spd} to {-spd} + 2.8
			set {-dodge} to 25
			add 5 to {-rew}
		else if {-m13} is 10:
			set {-tex} to "td:textures/gui/mob_golem.png"
			set {-hp} to round({-hp} * 1.72)
			set {-spd} to {-spd} - 1.3
			add 6 to {-rew}
		else if {-m13} is 11:
			set {-tex} to "td:textures/gui/mob_paladin.png"
			set {-hp} to round({-hp} * 1.35)
			set {-shield} to 1
			add 6 to {-rew}
		else if {-m13} is 12:
			set {-tex} to "td:textures/gui/mob_ravager.png"
			set {-hp} to round({-hp} * 1.85)
			set {-spd} to {-spd} - 0.8
			set {-bdmg} to 2
			add 8 to {-rew}
		else if {-m13} is 0:
			set {-tex} to "td:textures/gui/mob_voidwalker.png"
			set {-hp} to round({-hp} * 1.35)
			set {-spd} to {-spd} + 0.9
			set {-reg} to round({-hp} * 0.015)
			set {-dodge} to 15
			set {-bdmg} to 1
			add 9 to {-rew}

		set {-td-spawn-cd::%g%} to {-cd}
		set {-td-ea::%g%::%{-slot}%} to 1
		set {-td-eboss::%g%::%{-slot}%} to 0
		set {-td-ex::%g%::%{-slot}%} to {-sx}
		set {-td-ey::%g%::%{-slot}%} to {-sy}
		set {-td-eseg::%g%::%{-slot}%} to 2
		set {-td-ehp::%g%::%{-slot}%} to {-hp}
		set {-td-emhp::%g%::%{-slot}%} to {-hp}
		set {-td-espd::%g%::%{-slot}%} to {-spd}
		set {-td-erew::%g%::%{-slot}%} to {-rew}
		set {-td-ebdmg::%g%::%{-slot}%} to {-bdmg}
		set {-td-eregen::%g%::%{-slot}%} to {-reg}
		set {-td-eimm::%g%::%{-slot}%} to {-imm}
		set {-td-edodge::%g%::%{-slot}%} to {-dodge}
		set {-td-eshield::%g%::%{-slot}%} to {-shield}
		set {-td-eslow::%g%::%{-slot}%} to 0
		set {-td-eslow-f::%g%::%{-slot}%} to 0.6
		set {-td-efreeze::%g%::%{-slot}%} to 0
		set {-td-ebrittle::%g%::%{-slot}%} to 0
		set {-td-eburn::%g%::%{-slot}%} to 0
		set {-td-epoison::%g%::%{-slot}%} to 0
		set {-td-epop::%g%::%{-slot}%} to 0
		set {-td-etex::%g%::%{-slot}%} to {-tex}
		TdSyncImg(g, "e%{-slot}%", {-tex})
		TdSyncPos(g, "e%{-slot}%", {-sx}, {-sy})
		TdSyncShow(g, "e%{-slot}%")
		set {-hy} to {-sy} - 11
		TdSyncBar(g, "ehp%{-slot}%", {-hp}, {-hp})
		TdSyncPos(g, "ehp%{-slot}%", {-sx}, {-hy})
		TdSyncShow(g, "ehp%{-slot}%")
		stop

	# Спавн Босса (слот 12)
	if {-td-spawn-boss::%g%} > 0 and {-td-ea::%g%::12} is 0:
		set {-bk} to {-td-spawn-boss::%g%}
		set {-td-spawn-boss::%g%} to 0
		set {-bhp} to round((520 + {-bk} * {-bk} * 420) * {-dmul})
		set {-bspd} to 4.2 + {-bk} * 0.14
		if {-bspd} > 7.4:
			set {-bspd} to 7.4
		set {-brew} to 90 + {-bk} * 75
		set {-btex} to "td:textures/gui/mob_boss.png"
		set {-bk3} to {-bk} % 3
		set {-bk2} to {-bk} % 2
		if {-td-endless::%g%} is not 1 and {-w} is {-td-maxw::%g%}:
			set {-btex} to "td:textures/gui/mob_megaboss.png"
			set {-bhp} to round({-bhp} * 1.4)
		else if {-bk3} is 0:
			set {-btex} to "td:textures/gui/mob_megaboss.png"
			set {-bhp} to round({-bhp} * 1.4)
		else if {-bk} >= 3 and {-bk2} is 1:
			set {-btex} to "td:textures/gui/mob_iceboss.png"
			set {-bhp} to round({-bhp} * 1.15)
		set {-td-ea::%g%::12} to 1
		set {-td-eboss::%g%::12} to 1
		set {-td-ex::%g%::12} to {-sx}
		set {-td-ey::%g%::12} to {-sy}
		set {-td-eseg::%g%::12} to 2
		set {-td-ehp::%g%::12} to {-bhp}
		set {-td-emhp::%g%::12} to {-bhp}
		set {-td-espd::%g%::12} to {-bspd}
		set {-td-erew::%g%::12} to {-brew}
		set {-td-ebdmg::%g%::12} to 5
		set {-td-eregen::%g%::12} to 0
		set {-td-eimm::%g%::12} to 0
		set {-td-edodge::%g%::12} to 0
		set {-td-eshield::%g%::12} to 0
		set {-td-eslow::%g%::12} to 0
		set {-td-eslow-f::%g%::12} to 0.6
		set {-td-efreeze::%g%::12} to 0
		set {-td-ebrittle::%g%::12} to 0
		set {-td-eburn::%g%::12} to 0
		set {-td-epoison::%g%::12} to 0
		set {-td-epop::%g%::12} to 0
		set {-td-etex::%g%::12} to {-btex}
		set {-td-boss-vis::%g%} to 1
		TdSyncImg(g, "e12", {-btex})
		TdSyncPos(g, "e12", {-sx}, {-sy})
		TdSyncShow(g, "e12")
		set {-bhy} to {-sy} - 16
		TdSyncBar(g, "ehp12", {-bhp}, {-bhp})
		TdSyncPos(g, "ehp12", {-sx}, {-bhy})
		TdSyncShow(g, "ehp12")
		TdSyncBossBar(g, {-bhp}, {-bhp})
		TdSyncShow(g, "boss_bar")
		gui particle "explosion" count 16 at {-sx} {-sy} color "#EF4444" spread 36 to {-td-online::%g%::*}

function TdMoveEnemy(g: player, i: number, anim: number):
	if {-td-efreeze::%g%::%i%} > 0:
		remove 1 from {-td-efreeze::%g%::%i%}
		stop
	set {-spd} to {-td-espd::%g%::%i%}
	if {-td-eslow::%g%::%i%} > 0:
		remove 1 from {-td-eslow::%g%::%i%}
		if {-td-eimm::%g%::%i%} is 0:
			set {-spd} to {-spd} * {-td-eslow-f::%g%::%i%}
	set {-seg} to {-td-eseg::%g%::%i%}
	set {-x} to {-td-ex::%g%::%i%}
	set {-y} to {-td-ey::%g%::%i%}
	set {-tx} to {-td-wpx::%g%::%{-seg}%}
	set {-ty} to {-td-wpy::%g%::%{-seg}%}
	set {-dx} to {-tx} - {-x}
	set {-dy} to {-ty} - {-y}
	set {-dist} to sqrt({-dx} * {-dx} + {-dy} * {-dy})

	if {-dist} <= {-spd}:
		set {-x} to {-tx}
		set {-y} to {-ty}
		set {-tp-type} to {-td-wptp::%g%::%{-seg}%}
		add 1 to {-seg}
		# Мгновенная телепортация моба через портал (без скольжения по воздуху!)
		if {-tp-type} is set and {-tp-type} > 0:
			set {-pcol} to "#00E5FF"
			if {-tp-type} is 2:
				set {-pcol} to "#FF8800"
			gui particle "spark" count 8 at {-tx} {-ty} color {-pcol} spread 15 to {-td-online::%g%::*}
			set {-x} to {-td-wpx::%g%::%{-seg}%}
			set {-y} to {-td-wpy::%g%::%{-seg}%}
			add 1 to {-seg}
			set {-td-eslow::%g%::%i%} to 0
			if {-td-ehp::%g%::%i%} < {-td-emhp::%g%::%i%}:
				set {-pheal} to round({-td-emhp::%g%::%i%} * 0.05)
				add {-pheal} to {-td-ehp::%g%::%i%}
				if {-td-ehp::%g%::%i%} > {-td-emhp::%g%::%i%}:
					set {-td-ehp::%g%::%i%} to {-td-emhp::%g%::%i%}
				TdSyncBar(g, "ehp%i%", {-td-ehp::%g%::%i%}, 0)
			gui particle "magic" count 10 at {-x} {-y} color {-pcol} spread 18 to {-td-online::%g%::*}
			if {-td-eboss::%g%::%i%} is 1:
				gui float "&b&l⚡ ВАРП!" at {-x} {-y} color {-pcol} for 16 ticks to {-td-online::%g%::*}
			if {-td-tp-scd::%g%} is not set or {-td-tp-scd::%g%} <= 0:
				set {-td-tp-scd::%g%} to 2
				TdSyncSound(g, "entity.enderman.teleport", 0.22, 1.45)
			set {-td-ex::%g%::%i%} to {-x}
			set {-td-ey::%g%::%i%} to {-y}
			set {-td-eseg::%g%::%i%} to {-seg}
			TdSyncPos(g, "e%i%", {-x}, {-y})
			set {-hy} to {-y} - 11
			if {-td-eboss::%g%::%i%} is 1:
				set {-hy} to {-y} - 16
			TdSyncPos(g, "ehp%i%", {-x}, {-hy})
			stop
		if {-seg} > {-td-wpcnt::%g%}:
			set {-td-ea::%g%::%i%} to 0
			TdSyncHide(g, "e%i%")
			TdSyncHide(g, "ehp%i%")
			set {-dmg} to {-td-ebdmg::%g%::%i%}
			remove {-dmg} from {-td-hp::%g%}
			TdSyncSound(g, "entity.iron_golem.damage", 0.7, 0.8)
			shake camera of {-td-online::%g%::*} with intensity 1.6 for 8 ticks
			fade screen of {-td-online::%g%::*} to #FF1100 in 2 stay 2 out 8 ticks
			gui float "&c-%{-dmg}% HP!" at {-tx} {-ty} color "#EF4444" for 18 ticks to {-td-online::%g%::*}
			TdLog(g, "&c💔 Прорыв: -%{-dmg}% HP!")
			TdSyncHud(g)
			if {-td-hp::%g%} <= 0:
				TdLose(g)
			stop
	else:
		set {-x} to {-x} + ({-dx} / {-dist}) * {-spd}
		set {-y} to {-y} + ({-dy} / {-dist}) * {-spd}

	set {-td-ex::%g%::%i%} to {-x}
	set {-td-ey::%g%::%i%} to {-y}
	set {-td-eseg::%g%::%i%} to {-seg}
	TdSyncAnim(g, "e%i%", {-x}, {-y}, anim)
	set {-hy} to {-y} - 11
	if {-td-eboss::%g%::%i%} is 1:
		set {-hy} to {-y} - 16
	TdSyncAnim(g, "ehp%i%", {-x}, {-hy}, anim)

# ==========================================================
#  УМНЫЕ БАШНИ, ПРИОРИТЕТЫ ЦЕЛЕЙ И 18 СПЕЦИАЛИЗАЦИЙ ✦5А / ✦5Б
# ==========================================================

function TdTowerTick(g: player, tid: number):
	set {-type} to {-td-tt::%g%::%tid%}
	set {-lvl} to {-td-tl::%g%::%tid%}
	set {-tevo} to {-td-tevo::%g%::%tid%}
	set {-tprio} to {-td-tprio::%g%::%tid%}
	if {-tprio} is not set or {-tprio} <= 0:
		set {-tprio} to 1
	set {-tx} to {-td-tx::%g%::%tid%}
	set {-ty} to {-td-ty::%g%::%tid%}
	set {-evo} to 0
	if {-lvl} >= 5:
		set {-evo} to {-tevo}
		if {-evo} <= 0:
			set {-evo} to 1

	set {-rmul} to {-td-trngb::%g%::%tid%}
	if {-rmul} is not set:
		set {-rmul} to 1.0
	TdTowerRange(g, {-type}, {-lvl}, {-evo}, {-rmul})
	set {-range} to {-td-tmp-rng}
	set {-r2} to {-range} * {-range}

	set {-dmg} to 15
	set {-cd} to 2
	set {-pspd} to 46
	set {-ptex} to "td:textures/gui/proj_arrow.png"
	if {-type} is 2:
		set {-dmg} to 36
		set {-cd} to 5
		set {-pspd} to 34
		set {-ptex} to "td:textures/gui/proj_cannon.png"
	else if {-type} is 3:
		set {-dmg} to 8
		set {-cd} to 4
		set {-pspd} to 40
		set {-ptex} to "td:textures/gui/proj_frost.png"
	else if {-type} is 4:
		set {-dmg} to 32
		set {-cd} to 3
		set {-pspd} to 36
		set {-ptex} to "td:textures/gui/proj_mage.png"
	else if {-type} is 5:
		set {-dmg} to 20
		set {-cd} to 3
		set {-pspd} to 50
		set {-ptex} to "td:textures/gui/proj_tesla.png"
	else if {-type} is 6:
		set {-dmg} to 56
		set {-cd} to 6
		set {-pspd} to 64
		set {-ptex} to "td:textures/gui/proj_sniper.png"
	else if {-type} is 7:
		set {-dmg} to 12
		set {-cd} to 3
		set {-pspd} to 40
		set {-ptex} to "td:textures/gui/proj_poison.png"

	set {-bmul} to {-td-tbuff::%g%::%tid%}
	if {-bmul} is not set:
		set {-bmul} to 1.0
	set {-mapMul} to 1.0
	if {-td-map::%g%} is 2:
		set {-mapMul} to 1.1
	else if {-td-map::%g%} is 6:
		set {-mapMul} to 1.12
	set {-dmg} to round({-dmg} * (1 + ({-lvl} - 1) * 0.55) * {-bmul} * {-mapMul})
	if {-evo} > 0:
		if {-type} is 1 and {-evo} is 2:
			set {-dmg} to round({-dmg} * 1.65)
		else if {-type} is 6 and {-evo} is 2:
			set {-dmg} to round({-dmg} * 2.05)
		else:
			set {-dmg} to round({-dmg} * 1.4)
	if {-td-tfast::%g%::%tid%} is 1 and {-cd} > 1:
		remove 1 from {-cd}

	# Крио-Обелиск (#3): 5А Стужа (55% слоу + 18% фриз) / 5Б Хрупкий Лёд (+30% урона от всех башен!)
	if {-type} is 3:
		set {-hit-any} to 0
		loop 12 times:
			set {-ei} to %loop-number%
			if {-td-ea::%g%::%{-ei}%} is 1:
				set {-dx} to {-td-ex::%g%::%{-ei}%} - {-tx}
				set {-dy} to {-td-ey::%g%::%{-ei}%} - {-ty}
				if {-dx} * {-dx} + {-dy} * {-dy} <= {-r2}:
					set {-hit-any} to 1
					set {-frz} to 0
					if {-evo} is 1:
						set {-td-eslow-f::%g%::%{-ei}%} to 0.45
						if {-td-eboss::%g%::%{-ei}%} is 0 and {-td-eimm::%g%::%{-ei}%} is 0:
							chance of 18%:
								set {-frz} to 3
					else if {-evo} is 2:
						set {-td-eslow-f::%g%::%{-ei}%} to 0.55
						set {-td-ebrittle::%g%::%{-ei}%} to 10
					else:
						set {-td-eslow-f::%g%::%{-ei}%} to 0.6
					TdDamageEnemy(g, {-ei}, {-dmg}, 9, {-frz}, 1, 0)
		if {-hit-any} is 1:
			set {-td-tcd::%g%::%tid%} to {-cd}
			gui particle "ice" count 10 at {-tx} {-ty} spread 36 to {-td-online::%g%::*}
			TdSyncSound(g, "block.glass.break", 0.14, 1.85)
		stop

	# Выбор цели по приоритету башни: 1=Первый, 2=Макс.HP, 3=Слабый, 4=Быстрый
	set {-best} to 0
	set {-best-sc} to -999999999
	set {-second} to 0
	loop 12 times:
		set {-ei} to %loop-number%
		if {-td-ea::%g%::%{-ei}%} is 1:
			set {-dx} to {-td-ex::%g%::%{-ei}%} - {-tx}
			set {-dy} to {-td-ey::%g%::%{-ei}%} - {-ty}
			if {-dx} * {-dx} + {-dy} * {-dy} <= {-r2}:
				set {-es} to {-td-eseg::%g%::%{-ei}%}
				set {-remd} to abs({-td-wpx::%g%::%{-es}%} - {-td-ex::%g%::%{-ei}%}) + abs({-td-wpy::%g%::%{-es}%} - {-td-ey::%g%::%{-ei}%})
				set {-prog} to {-es} * 1000 - round({-remd})
				set {-cand-sc} to {-prog}
				if {-tprio} is 2:
					set {-cand-sc} to {-td-ehp::%g%::%{-ei}%} * 100 + {-es}
				else if {-tprio} is 3:
					set {-cand-sc} to (10000000 - {-td-ehp::%g%::%{-ei}%}) * 10 + {-es}
				else if {-tprio} is 4:
					set {-cand-sc} to round({-td-espd::%g%::%{-ei}%} * 1000) * 100 + {-es}
				if {-cand-sc} > {-best-sc}:
					set {-second} to {-best}
					set {-best-sc} to {-cand-sc}
					set {-best} to {-ei}
				else if {-second} is 0:
					set {-second} to {-ei}

	if {-best} is 0:
		stop

	set {-td-tcd::%g%::%tid%} to {-cd}
	set {-ttrue} to {-td-ttrue::%g%::%tid%}
	TdSpawnProjectile(g, {-tx}, {-ty}, {-best}, {-type}, {-evo}, {-dmg}, {-pspd}, {-ptex}, {-ttrue})

	# Баллиста 5А (Шквал): второй снаряд по второй цели!
	if {-type} is 1 and {-evo} is 1 and {-second} > 0:
		TdSpawnProjectile(g, {-tx}, {-ty}, {-second}, 1, 1, {-dmg}, {-pspd}, {-ptex}, {-ttrue})

function TdSpawnProjectile(g: player, sx: number, sy: number, tgt: number, ptype: number, evo: number, dmg: number, spd: number, tex: text, trueHit: number):
	set {-ps} to 0
	loop 6 times:
		set {-k} to %loop-number%
		if {-td-pra::%g%::%{-k}%} is 0 and {-ps} is 0:
			set {-ps} to {-k}
	if {-ps} is 0:
		TdImpact(g, tgt, ptype, evo, dmg, {-td-ex::%g%::%tgt%}, {-td-ey::%g%::%tgt%}, trueHit)
		stop
	set {-td-pra::%g%::%{-ps}%} to 1
	add 1 to {-td-prcnt::%g%}
	set {-td-prx::%g%::%{-ps}%} to sx
	set {-td-pry::%g%::%{-ps}%} to sy
	set {-td-prtgt::%g%::%{-ps}%} to tgt
	set {-td-prtype::%g%::%{-ps}%} to ptype
	set {-td-prevo::%g%::%{-ps}%} to evo
	set {-td-prdmg::%g%::%{-ps}%} to dmg
	set {-td-prspd::%g%::%{-ps}%} to spd
	set {-td-prtrue::%g%::%{-ps}%} to trueHit
	TdSyncImg(g, "pr%{-ps}%", tex)
	TdSyncPos(g, "pr%{-ps}%", sx, sy)
	TdSyncShow(g, "pr%{-ps}%")

function TdMoveProjectiles(g: player, anim: number):
	loop 6 times:
		set {-k} to %loop-number%
		if {-td-pra::%g%::%{-k}%} is 1:
			set {-tgt} to {-td-prtgt::%g%::%{-k}%}
			if {-td-ea::%g%::%{-tgt}%} is not 1:
				set {-td-pra::%g%::%{-k}%} to 0
				remove 1 from {-td-prcnt::%g%}
				TdSyncHide(g, "pr%{-k}%")
			else:
				set {-px} to {-td-prx::%g%::%{-k}%}
				set {-py} to {-td-pry::%g%::%{-k}%}
				set {-tx} to {-td-ex::%g%::%{-tgt}%}
				set {-ty} to {-td-ey::%g%::%{-tgt}%}
				set {-spd} to {-td-prspd::%g%::%{-k}%}
				set {-dx} to {-tx} - {-px}
				set {-dy} to {-ty} - {-py}
				set {-dist} to sqrt({-dx} * {-dx} + {-dy} * {-dy})
				if {-dist} <= {-spd}:
					set {-td-pra::%g%::%{-k}%} to 0
					remove 1 from {-td-prcnt::%g%}
					TdSyncHide(g, "pr%{-k}%")
					TdImpact(g, {-tgt}, {-td-prtype::%g%::%{-k}%}, {-td-prevo::%g%::%{-k}%}, {-td-prdmg::%g%::%{-k}%}, {-tx}, {-ty}, {-td-prtrue::%g%::%{-k}%})
				else:
					set {-nx} to {-px} + ({-dx} / {-dist}) * {-spd}
					set {-ny} to {-py} + ({-dy} / {-dist}) * {-spd}
					set {-td-prx::%g%::%{-k}%} to {-nx}
					set {-td-pry::%g%::%{-k}%} to {-ny}
					TdSyncAnim(g, "pr%{-k}%", {-nx}, {-ny}, anim)

function TdClearProjectiles(g: player):
	set {-td-prcnt::%g%} to 0
	loop 6 times:
		set {-k} to %loop-number%
		set {-td-pra::%g%::%{-k}%} to 0
		TdSyncHide(g, "pr%{-k}%")

function TdImpact(g: player, tgt: number, ptype: number, evo: number, dmg: number, hx: number, hy: number, trueHit: number):
	if ptype is 2:
		# Мортира: 5А Напалм (мега-сплеш + ожог) / 5Б Кластер (x1.45 урона + контузия-стан)
		gui particle "explosion" count 12 at hx hy spread 28 to {-td-online::%g%::*}
		TdSyncSound(g, "entity.generic.explode", 0.15, 1.65)
		set {-rad2} to 1600
		set {-fdmg} to dmg
		set {-stun} to 0
		if evo is 1:
			set {-rad2} to 3200
			gui particle "fire" count 10 at hx hy spread 32 to {-td-online::%g%::*}
		else if evo is 2:
			set {-rad2} to 2304
			set {-fdmg} to round(dmg * 1.45)
			set {-stun} to 2
			gui particle "spark" count 12 at hx hy color "#F59E0B" spread 28 to {-td-online::%g%::*}
		loop 12 times:
			set {-si} to %loop-number%
			if {-td-ea::%g%::%{-si}%} is 1:
				set {-sdx} to {-td-ex::%g%::%{-si}%} - hx
				set {-sdy} to {-td-ey::%g%::%{-si}%} - hy
				if {-sdx} * {-sdx} + {-sdy} * {-sdy} <= {-rad2}:
					set {-mstun} to {-stun}
					if {-td-eboss::%g%::%{-si}%} is 1 or {-td-eimm::%g%::%{-si}%} is 1:
						set {-mstun} to 0
					TdDamageEnemy(g, {-si}, {-fdmg}, 0, {-mstun}, 1, 0)
					if evo is 1 and {-td-ea::%g%::%{-si}%} is 1:
						set {-td-eburn::%g%::%{-si}%} to 6
						set {-td-eburn-d::%g%::%{-si}%} to round(dmg * 0.3)
	else if ptype is 4:
		# Аркан-Шпиль: 5А Аннигилятор Боссов (x2.2 + 5% HP) / 5Б Сингулярность (сплеш + отброс назад!)
		set {-fdmg} to dmg
		if evo is 1:
			if {-td-eboss::%g%::%tgt%} is 1:
				set {-fdmg} to round({-fdmg} * 2.2)
			add round({-td-emhp::%g%::%tgt%} * 0.05) to {-fdmg}
			gui particle "magic" count 9 at hx hy color "#D946EF" spread 20 to {-td-online::%g%::*}
			TdSyncSound(g, "entity.illusioner.cast_spell", 0.17, 1.5)
			TdDamageEnemy(g, tgt, {-fdmg}, 0, 0, 1, 0)
		else if evo is 2:
			gui particle "magic" count 12 at hx hy color "#38BDF8" spread 26 to {-td-online::%g%::*}
			TdSyncSound(g, "entity.enderman.teleport", 0.16, 1.75)
			# Отбрасываем обычного моба к предыдущему узлу текущего сегмента (с шансом 40%)!
			if {-td-eboss::%g%::%tgt%} is 0 and {-td-ea::%g%::%tgt%} is 1:
				chance of 40%:
					set {-pseg} to {-td-eseg::%g%::%tgt%} - 1
					if {-pseg} >= 1 and {-td-wptp::%g%::%{-pseg}%} is not set:
						set {-bx} to ({-td-ex::%g%::%tgt%} + {-td-wpx::%g%::%{-pseg}%}) / 2
						set {-by} to ({-td-ey::%g%::%tgt%} + {-td-wpy::%g%::%{-pseg}%}) / 2
						set {-td-ex::%g%::%tgt%} to {-bx}
						set {-td-ey::%g%::%tgt%} to {-by}
						TdSyncPos(g, "e%tgt%", {-bx}, {-by})
						set {-bhy} to {-by} - 11
						TdSyncPos(g, "ehp%tgt%", {-bx}, {-bhy})
			TdDamageEnemy(g, tgt, round(dmg * 1.15), 0, 0, 1, 0)
			loop 12 times:
				set {-si} to %loop-number%
				if {-si} is not tgt and {-td-ea::%g%::%{-si}%} is 1:
					set {-sdx} to {-td-ex::%g%::%{-si}%} - hx
					set {-sdy} to {-td-ey::%g%::%{-si}%} - hy
					if {-sdx} * {-sdx} + {-sdy} * {-sdy} <= 1764:
						TdDamageEnemy(g, {-si}, round(dmg * 0.65), 0, 0, 1, 0)
		else:
			gui particle "magic" count 7 at hx hy spread 18 to {-td-online::%g%::*}
			TdSyncSound(g, "entity.illusioner.cast_spell", 0.17, 1.5)
			TdDamageEnemy(g, tgt, {-fdmg}, 0, 0, 1, 0)
	else if ptype is 5:
		# Тесла: 5А Цепной Шторм (6 целей + стан) / 5Б Сверхпроводник (x1.8 урон + сжигает щит и реген!)
		gui particle "spark" count 10 at hx hy color "#38BDF8" spread 24 to {-td-online::%g%::*}
		TdSyncSound(g, "entity.lightning_bolt.impact", 0.13, 1.9)
		set {-maxh} to 3
		set {-crad2} to 3844
		set {-cmul} to 0.75
		set {-stun} to 0
		set {-fdmg} to dmg
		if evo is 1:
			set {-maxh} to 6
			set {-crad2} to 6400
			set {-cmul} to 0.9
			set {-stun} to 2
		else if evo is 2:
			set {-maxh} to 2
			set {-crad2} to 4624
			set {-cmul} to 1.0
			set {-fdmg} to round(dmg * 1.8)
			if {-td-eshield::%g%::%tgt%} is 1 or {-td-eregen::%g%::%tgt%} > 0:
				set {-td-eshield::%g%::%tgt%} to 0
				set {-td-eregen::%g%::%tgt%} to 0
				gui float "&b⚡ ЩИТ СБИТ!" at hx hy color "#38BDF8" for 12 ticks to {-td-online::%g%::*}
		set {-mstun} to {-stun}
		if {-td-eboss::%g%::%tgt%} is 1 or {-td-eimm::%g%::%tgt%} is 1:
			set {-mstun} to 0
		TdDamageEnemy(g, tgt, {-fdmg}, 0, {-mstun}, 1, 1)
		set {-hits} to 1
		loop 12 times:
			set {-si} to %loop-number%
			if {-si} is not tgt and {-hits} < {-maxh} and {-td-ea::%g%::%{-si}%} is 1:
				set {-sdx} to {-td-ex::%g%::%{-si}%} - hx
				set {-sdy} to {-td-ey::%g%::%{-si}%} - hy
				if {-sdx} * {-sdx} + {-sdy} * {-sdy} <= {-crad2}:
					if evo is 2:
						set {-td-eshield::%g%::%{-si}%} to 0
						set {-td-eregen::%g%::%{-si}%} to 0
					set {-cstun} to {-stun}
					if {-td-eboss::%g%::%{-si}%} is 1 or {-td-eimm::%g%::%{-si}%} is 1:
						set {-cstun} to 0
					TdDamageEnemy(g, {-si}, round({-fdmg} * {-cmul}), 0, {-cstun}, 1, 0)
					add 1 to {-hits}
	else if ptype is 6:
		# Рейлган: 5А Палач (крит 45% + Казнь <22% HP) / 5Б Гаусс-Калибр (пробитие брони + +30% Боссам)
		set {-fdmg} to dmg
		set {-pierce} to 0
		if evo is 1:
			chance of 45%:
				set {-fdmg} to round(dmg * 2.5)
				gui float "&c&l-%{-fdmg}% КРИТ!" at hx hy color "#FF4444" for 14 ticks to {-td-online::%g%::*}
				gui particle "spark" count 10 at hx hy color "#EF4444" spread 24 to {-td-online::%g%::*}
			if {-td-eboss::%g%::%tgt%} is 0 and {-td-ehp::%g%::%tgt%} <= {-td-emhp::%g%::%tgt%} * 0.22:
				set {-fdmg} to 999999
				gui float "&4&l☠ КАЗНЬ!" at hx hy color "#EF4444" for 16 ticks to {-td-online::%g%::*}
		else if evo is 2:
			set {-pierce} to 1
			if {-td-eboss::%g%::%tgt%} is 1:
				set {-fdmg} to round({-fdmg} * 1.3)
			gui particle "spark" count 9 at hx hy color "#06B6D4" spread 20 to {-td-online::%g%::*}
		else:
			chance of 25%:
				set {-fdmg} to dmg * 2
				gui float "&c-%{-fdmg}%!" at hx hy color "#FF6B6B" for 12 ticks to {-td-online::%g%::*}
				gui particle "spark" count 8 at hx hy color "#EF4444" spread 18 to {-td-online::%g%::*}
		TdSyncSound(g, "entity.arrow.hit_player", 0.22, 1.6)
		TdDamageEnemy(g, tgt, {-fdmg}, 0, 0, 1, {-pierce})
	else if ptype is 7:
		# Чумной Реактор: 5А Пандемия (облако чумы) / 5Б Био-Взрыв (x1.5 кислота + взрыв туши при смерти!)
		gui particle "poison" count 8 at hx hy spread 22 to {-td-online::%g%::*}
		TdSyncSound(g, "entity.splash_potion.break", 0.18, 1.4)
		TdDamageEnemy(g, tgt, dmg, 0, 0, 1, 0)
		if {-td-ea::%g%::%tgt%} is 1:
			set {-td-epoison::%g%::%tgt%} to 10
			if evo is 2:
				set {-td-epoison-d::%g%::%tgt%} to round(dmg * 1.05)
				set {-td-epop::%g%::%tgt%} to 1
			else:
				set {-td-epoison-d::%g%::%tgt%} to round(dmg * 0.7)
		if evo is 1:
			loop 12 times:
				set {-si} to %loop-number%
				if {-si} is not tgt and {-td-ea::%g%::%{-si}%} is 1:
					set {-sdx} to {-td-ex::%g%::%{-si}%} - hx
					set {-sdy} to {-td-ey::%g%::%{-si}%} - hy
					if {-sdx} * {-sdx} + {-sdy} * {-sdy} <= 2304:
						set {-td-epoison::%g%::%{-si}%} to 10
						set {-td-epoison-d::%g%::%{-si}%} to round(dmg * 0.65)
	else:
		# Баллиста: обычная / 5А Шквал / 5Б Пронзатель (игнор щита и уворота + 35% быстрым врагам!)
		TdSyncSound(g, "entity.arrow.shoot", 0.17, 1.45)
		set {-fdmg} to dmg
		set {-byp} to trueHit
		set {-prc} to 0
		if evo is 2:
			set {-byp} to 1
			set {-prc} to 1
			if {-td-espd::%g%::%tgt%} >= 8.0:
				set {-fdmg} to round({-fdmg} * 1.35)
		TdDamageEnemy(g, tgt, {-fdmg}, 0, 0, {-byp}, {-prc})

function TdDamageEnemy(g: player, i: number, dmg: number, slow: number, freeze: number, bypassDodge: number, pierceShield: number):
	if {-td-ea::%g%::%i%} is not 1:
		stop
	if bypassDodge is 0 and {-td-edodge::%g%::%i%} > 0:
		chance of {-td-edodge::%g%::%i%}%:
			gui float "&dУКЛОН!" at {-td-ex::%g%::%i%} {-td-ey::%g%::%i%} color "#C084FC" for 10 ticks to {-td-online::%g%::*}
			stop
	set {-realDmg} to dmg
	# Метка Хрупкого Льда от Крио-Обелиска 5Б (+30% входящего урона!)
	if {-td-ebrittle::%g%::%i%} > 0 and {-realDmg} < 50000:
		set {-realDmg} to round({-realDmg} * 1.3)
	# Энергощит Храмовника (-35% урона, если атака не бронебойная)
	if pierceShield is 0 and {-td-eshield::%g%::%i%} is 1 and {-realDmg} < 50000:
		set {-realDmg} to round({-realDmg} * 0.65)
	remove {-realDmg} from {-td-ehp::%g%::%i%}
	if slow > 0:
		set {-td-eslow::%g%::%i%} to slow
	if freeze > 0:
		set {-td-efreeze::%g%::%i%} to freeze
	if {-td-ehp::%g%::%i%} <= 0:
		set {-was-pop} to {-td-epop::%g%::%i%}
		set {-dead-mhp} to {-td-emhp::%g%::%i%}
		set {-td-ea::%g%::%i%} to 0
		set {-kx} to {-td-ex::%g%::%i%}
		set {-ky} to {-td-ey::%g%::%i%}
		TdSyncHide(g, "e%i%")
		TdSyncHide(g, "ehp%i%")
		set {-rew} to {-td-erew::%g%::%i%}
		set {-pcnt} to size of {-td-team::%g%::*}
		set {-share} to {-rew}
		if {-pcnt} is 2:
			set {-share} to round({-rew} * 0.65)
		else if {-pcnt} is 3:
			set {-share} to round({-rew} * 0.5)
		else if {-pcnt} >= 4:
			set {-share} to round({-rew} * 0.42)
		loop {-td-team::%g%::*}:
			set {-tp} to %loop-value%
			add {-share} to {-td-gold::%{-tp}%}
		set {-sc-kill} to {-rew}
		if {-td-endless::%g%} is 1:
			set {-sc-kill} to round({-sc-kill} * 1.25)
		if {-td-map::%g%} is 5:
			set {-sc-kill} to round({-sc-kill} * 1.5)
		else if {-td-map::%g%} is 6:
			set {-sc-kill} to round({-sc-kill} * 1.4)
		add {-sc-kill} to {-td-score::%g%}
		gui float "&6+%{-share}%з" at {-kx} {-ky} color "#FACC15" for 14 ticks to {-td-online::%g%::*}
		gui particle "gold" count 6 at {-kx} {-ky} spread 16 to {-td-online::%g%::*}
		if {-td-eboss::%g%::%i%} is 1:
			set {-td-boss-vis::%g%} to 0
			TdSyncHide(g, "boss_bar")
			gui particle "gold" count 24 at {-kx} {-ky} spread 44 to {-td-online::%g%::*}
			TdLog(g, "&6🏆 Босс повержен!")
			TdSyncSound(g, "ui.toast.challenge_complete", 0.7, 1.1)
		TdSyncGoldScore(g)
		# Трупный Био-Взрыв Чумного Реактора 5Б!
		if {-was-pop} is 1:
			set {-pop-dmg} to round({-dead-mhp} * 0.12) + 25
			gui particle "poison" count 14 at {-kx} {-ky} spread 32 to {-td-online::%g%::*}
			gui float "&a☣ БИО-ВЗРЫВ!" at {-kx} {-ky} color "#4ADE80" for 12 ticks to {-td-online::%g%::*}
			loop 12 times:
				set {-pi} to %loop-number%
				if {-td-ea::%g%::%{-pi}%} is 1:
					set {-pdx} to {-td-ex::%g%::%{-pi}%} - {-kx}
					set {-pdy} to {-td-ey::%g%::%{-pi}%} - {-ky}
					if {-pdx} * {-pdx} + {-pdy} * {-pdy} <= 2304:
						TdDamageEnemy(g, {-pi}, {-pop-dmg}, 0, 0, 1, 0)
	else:
		TdSyncBar(g, "ehp%i%", {-td-ehp::%g%::%i%}, 0)

# ==========================================================
#  ПОБЕДА, ПОРАЖЕНИЕ, БЕСКОНЕЧНОЕ ПРОДОЛЖЕНИЕ И РЕКОРДЫ
# ==========================================================

function TdLose(g: player):
	set {-td-over::%g%} to 1
	set {-td-in-wave::%g%} to 0
	TdClearProjectiles(g)
	if {-td-endless::%g%} is 1:
		TdSyncTxt(g, "end_title", "&d&lФИНАЛ ВЫЖИВАНИЯ! (Волна %{-td-wave::%g%}%)")
	else:
		TdSyncTxt(g, "end_title", "&c&lБАЗА ПАЛА! (Волна %{-td-wave::%g%}%/%{-td-maxw::%g%}%)")
	TdSyncTxt(g, "end_sub", "&fСчёт: &e%{-td-score::%g%}% &7— нажми &eR &7(рестарт) или &eM &7(меню)")
	TdSyncHide(g, "end_endless_btn")
	TdSyncShow(g, "end_title")
	TdSyncShow(g, "end_sub")
	TdLog(g, "&c✖ Конец на в.%{-td-wave::%g%}%")
	TdSaveScore(g)

function TdWin(g: player):
	set {-td-over::%g%} to 1
	set {-wbon} to {-td-hp::%g%} * 100 * {-td-diff::%g%}
	if {-td-map::%g%} is 5:
		set {-wbon} to round({-wbon} * 1.5)
	else if {-td-map::%g%} is 6:
		set {-wbon} to round({-wbon} * 1.4)
	add {-wbon} to {-td-score::%g%}
	TdSyncHud(g)
	TdSyncTxt(g, "end_title", "&6&lПОБЕДА! ВСЕ %{-td-maxw::%g%}% ВОЛН ПРОЙДЕНЫ!")
	TdSyncTxt(g, "end_sub", "&aСчёт: &e%{-td-score::%g%}% &8| &eR &7— заново &8| &eM &7— меню &8| &dE — ∞ режим!")
	TdSyncShow(g, "end_title")
	TdSyncShow(g, "end_sub")
	TdSyncShow(g, "end_endless_btn")
	fade screen of {-td-online::%g%::*} to #FFD700 in 3 stay 4 out 14 ticks
	gui particle "gold" count 32 at -56 -10 spread 80 to {-td-online::%g%::*}
	TdLog(g, "&6🏆 ПОБЕДА! %{-td-score::%g%}% очк.")
	TdSyncSound(g, "ui.toast.challenge_complete", 0.9, 1.0)
	TdSaveScore(g)

function TdSaveScore(g: player):
	set {-sc} to {-td-score::%g%}
	set {-m} to {-td-map::%g%}
	set {-mstr} to "&aДолина"
	if {-m} is 2:
		set {-mstr} to "&6Каньон"
	else if {-m} is 3:
		set {-mstr} to "&bЦитадель"
	else if {-m} is 4:
		set {-mstr} to "&2Болото"
	else if {-m} is 5:
		set {-mstr} to "&dРазлом"
	else if {-m} is 6:
		set {-mstr} to "&3Нексус"
	set {-wstr} to "В.%{-td-wave::%g%}%"
	if {-td-endless::%g%} is 1:
		set {-wstr} to "&dВ.%{-td-wave::%g%}% ∞"
	set {-meta} to "%{-mstr}% &7%{-wstr}%"
	loop {-td-team::%g%::*}:
		set {-tp} to %loop-value%
		if {td::lb::%{-tp}%} is not set:
			set {td::lb::%{-tp}%} to {-sc}
			set {td::lb_meta::%{-tp}%} to {-meta}
		else if {-sc} >= {td::lb::%{-tp}%}:
			set {td::lb::%{-tp}%} to {-sc}
			set {td::lb_meta::%{-tp}%} to {-meta}
