# ==========================================================
#  td.sc — Tower Defense Ultra HD v6 (ScriptCraft 0.8.3)
#          6 unique HD maps (including Chrono-Nexus with mob TELEPORTERS!)
#          9 smart towers: TARGET PRIORITIES [T] + EVOLUTION FORK ✦5A / ✦5B (18 branches!)
#          Endless Mode (Endless ∞) | Next Wave Radar in HUD
#          Hall of Fame GUI (3D Top-3 Podium + Top-12) & Encyclopedia GUI (Towers & Bestiary)
#          16 enemy types 64x64 HD | Co-op 1..4 players | 60 FPS Tween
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
			send "&eUsage: &f/td coop <player_name> &7(up to 4 players!)" to player
			stop
		if arg-2 is player:
			send "&cYou cannot invite yourself!" to player
			stop
		if {-td-team::%player%::*} is empty:
			add %player% to {-td-team::%player%::*}
		set {-cnt} to size of {-td-team::%player%::*}
		if {-cnt} >= 4:
			send "&cYour team is already full (4 players max)!" to player
			stop
		set {-td-inv::%arg-2%} to %player%
		send "&aInvitation sent to &f%arg-2%&a! Once everyone joins, press &e▶ PLAY&a." to player
		send "&6[Tower Defense] &e%player% &finvites you to co-op (up to 4 players)! Type &a/td join" to arg-2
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
			send "&cYou have no active invitations or co-op match to reconnect to." to player
			stop
		set {-host} to {-td-inv::%player%}
		delete {-td-inv::%player%}
		if {-host} is not online:
			send "&cHost %{-host}% is offline!" to player
			stop
		if {-td-team::%{-host}%::*} is empty:
			add {-host} to {-td-team::%{-host}%::*}
		if {-td-team::%{-host}%::*} does not contain %player%:
			if size of {-td-team::%{-host}%::*} >= 4:
				send "&cTeam is already full (4/4)!" to player
				stop
			add %player% to {-td-team::%{-host}%::*}
		if {-td-active::%{-host}%} is 1:
			TdReconnect({-host}, player)
			stop
		set {-members} to join {-td-team::%{-host}%::*} with ", "
		send "&aYou are in a team with &e%{-members}%&a! Waiting for host &f%{-host}% &ato start" to player
		send "&a%player% joined! Team: &e%{-members}% &7— press ▶ PLAY in /td!" to {-host}
		play sound entity.player.levelup to {-host} with volume 0.5 pitch 1.4
		TdRefreshMenuInfo({-host})
		stop
	TdOpenMenu(player)

# --- Hotkeys (1..9 towers, T — target, X — sell, E — endless, Space — wave/speed) ---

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
		TdLog({-g}, "&a⚙ Auto-Wave: ON")
	else:
		set {-td-auto::%{-g}%} to 0
		TdLog({-g}, "&7⚙ Auto-Wave: OFF")

on toggle "cursortog":
	set {-g} to {-td-host::%player%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	if %value% is "true":
		set {-td-cur-on::%player%} to 1
		if {-td-tool::%player%} > 0 or {-td-sell::%player%} is 1 or {-td-prio-m::%player%} is 1:
			show screen element "cursor_icon" to player
		set text of screen element "status_txt" for player to "&bCursor tool icon enabled &8(C — toggle)"
	else:
		set {-td-cur-on::%player%} to 0
		hide screen element "cursor_icon" from player
		set text of screen element "status_txt" for player to "&7Cursor tool icon hidden &8(C — restore)"

function TdToggleCursorKey(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1:
		stop
	if {-td-cur-on::%p%} is 0:
		set {-td-cur-on::%p%} to 1
		set value of screen element "cursortog" for p to true
		if {-td-tool::%p%} > 0 or {-td-sell::%p%} is 1 or {-td-prio-m::%p%} is 1:
			show screen element "cursor_icon" to p
		set text of screen element "status_txt" for p to "&bCursor tool icon enabled"
	else:
		set {-td-cur-on::%p%} to 0
		set value of screen element "cursortog" for p to false
		hide screen element "cursor_icon" from p
		set text of screen element "status_txt" for p to "&7Cursor tool icon disabled"
	play sound ui.button.click to p with volume 0.35 pitch 1.4

# --- Game Loop (x1 = 5 ticks/sec + 4-tick 60 FPS tween; x2 = 10 ticks/sec + 2-tick 60 FPS tween) ---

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
				send "&e[TD Co-op] &7You left the game screen. Rejoin anytime: &a/td join" to p
			if size of {-td-online::%{-g}%::*} > 0:
				TdLog({-g}, "&e↩ %p% left")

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
	TdLog(g, "&a↪ %p% joined!")
	play sound entity.player.levelup to p with volume 0.5 pitch 1.3

# ==========================================================
#  SYNC HELPERS, WAVE RADAR & EVENT LOG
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
				list from {-td-log::%g%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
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

# --- Next Wave Radar Calculation (icon + short HUD tag + counter-pick hint) ---
function TdCalcNextWaveRadar(g: player):
	set {-nw} to {-td-wave::%g%} + 1
	set {-mw} to {-td-maxw::%g%}
	set {-end} to {-td-endless::%g%}
	if {-end} is not 1 and {-nw} > {-mw}:
		set {-r-ico} to "td:textures/gui/icon_trophy.png"
		set {-r-hud} to "&6&l🏆 FINALE!"
		set {-r-hint} to "&6Final wave cleared!"
		stop
	set {-rem5} to {-nw} % 5
	if {-rem5} is 0:
		set {-bk} to round({-nw} / 5)
		set {-bk3} to {-bk} % 3
		set {-bk2} to {-bk} % 2
		if {-end} is not 1 and {-nw} is {-mw}:
			set {-r-ico} to "td:textures/gui/mob_megaboss.png"
			set {-r-hud} to "&4☠ W.%{-nw}%: Overlord!"
			set {-r-hint} to "&4☠ RADAR W.%{-nw}%: Final Boss Void Overlord! Prepare Arcane 5A & Railgun!"
		else if {-bk3} is 0:
			set {-r-ico} to "td:textures/gui/mob_megaboss.png"
			set {-r-hud} to "&4☠ W.%{-nw}%: Overlord!"
			set {-r-hint} to "&4☠ RADAR W.%{-nw}%: Mega-Boss Void Overlord! Set Max HP focus [T]!"
		else if {-bk} >= 3 and {-bk2} is 1:
			set {-r-ico} to "td:textures/gui/mob_iceboss.png"
			set {-r-hud} to "&b☠ W.%{-nw}%: Frost Emp."
			set {-r-hint} to "&b☠ RADAR W.%{-nw}%: Boss Frost Emperor! Enable Max HP priority [T]!"
		else:
			set {-r-ico} to "td:textures/gui/mob_boss.png"
			set {-r-hud} to "&c☠ W.%{-nw}%: Archfiend"
			set {-r-hint} to "&c☠ RADAR W.%{-nw}%: Boss Archfiend! Arcane Spire & Railgun are effective!"
		stop

	set {-m13} to {-nw} % 13
	set {-r-ico} to "td:textures/gui/mob_slime.png"
	set {-r-hud} to "&aW.%{-nw}%: Slimes"
	set {-r-hint} to "&a📡 Next Wave %{-nw}%: Green Slimes (normal) — great farming for Mints"
	if {-m13} is 2:
		set {-r-ico} to "td:textures/gui/mob_goblin.png"
		set {-r-hud} to "&eW.%{-nw}%: Goblin &7[Fast]"
		set {-r-hint} to "&e📡 Next Wave %{-nw}%: Goblin Raiders (very fast!) — Cryo-Obelisk recommended"
	else if {-m13} is 3:
		set {-r-ico} to "td:textures/gui/mob_orc.png"
		set {-r-hud} to "&2W.%{-nw}%: Orcs &7[HP+]"
		set {-r-hint} to "&2📡 Next Wave %{-nw}%: Battle Orcs (high HP) — Mortar & Reactor shine here"
	else if {-m13} is 4:
		set {-r-ico} to "td:textures/gui/mob_spider.png"
		set {-r-hud} to "&cW.%{-nw}%: Spiders &7[Swarm]"
		set {-r-hint} to "&c📡 Next Wave %{-nw}%: Cave Spiders (fast swarm!) — use Mortar splash & Tesla"
	else if {-m13} is 5:
		set {-r-ico} to "td:textures/gui/mob_knight.png"
		set {-r-hud} to "&7W.%{-nw}%: Knights &7[Tank]"
		set {-r-hint} to "&7📡 Next Wave %{-nw}%: Dark Knights (+38% HP) — break them with Arcane & Poison"
	else if {-m13} is 6:
		set {-r-ico} to "td:textures/gui/mob_ghost.png"
		set {-r-hud} to "&bW.%{-nw}%: Ghost &7[Fast]"
		set {-r-hint} to "&b📡 Next Wave %{-nw}%: Ghosts (fast) — set target priority to Fastest [T]!"
	else if {-m13} is 7:
		set {-r-ico} to "td:textures/gui/mob_necromancer.png"
		set {-r-hud} to "&5W.%{-nw}%: Necro &d[Regen]"
		set {-r-hint} to "&5📡 Next Wave %{-nw}%: Necromancers (3.5% HP/tick regen!) — Tesla 5B disables regen!"
	else if {-m13} is 8:
		set {-r-ico} to "td:textures/gui/mob_blaze.png"
		set {-r-hud} to "&6W.%{-nw}%: Blaze &6[NoSlow]"
		set {-r-hint} to "&6📡 Next Wave %{-nw}%: Blazes (slow immune!) — bring pure burst damage"
	else if {-m13} is 9:
		set {-r-ico} to "td:textures/gui/mob_assassin.png"
		set {-r-hud} to "&dW.%{-nw}%: Assassin &d[Dodge]"
		set {-r-hint} to "&d📡 Next Wave %{-nw}%: Shadow Assassins (25% arrow dodge!) — Arcane, Tesla, or Beacon 5B!"
	else if {-m13} is 10:
		set {-r-ico} to "td:textures/gui/mob_golem.png"
		set {-r-hud} to "&fW.%{-nw}%: Golem &7[Tank]"
		set {-r-hint} to "&f📡 Next Wave %{-nw}%: Iron Golems (+72% HP!) — Railgun & Cryo 5B (+30% dmg)"
	else if {-m13} is 11:
		set {-r-ico} to "td:textures/gui/mob_paladin.png"
		set {-r-hud} to "&bW.%{-nw}%: Templar &b[Shield]"
		set {-r-hint} to "&b📡 Next Wave %{-nw}%: Aegis Templars (-35% dmg shield!) — Tesla 5B & Ballista 5B!"
	else if {-m13} is 12:
		set {-r-ico} to "td:textures/gui/mob_ravager.png"
		set {-r-hud} to "&4W.%{-nw}%: Ravager &c[-2HP]"
		set {-r-hint} to "&4📡 Next Wave %{-nw}%: Ravagers (+85% HP, deal -2 base HP!) — heavy crowd control!"
	else if {-m13} is 0:
		set {-r-ico} to "td:textures/gui/mob_voidwalker.png"
		set {-r-hud} to "&5W.%{-nw}%: Voidwalk &d[Elite]"
		set {-r-hint} to "&5📡 Next Wave %{-nw}%: Voidwalkers (regen + 15% dodge) — dangerous elite!"

function TdSyncHud(g: player):
	set {-sp} to "x1"
	if {-td-speed::%g%} is 2:
		set {-sp} to "&b&lx2"
	set {-m} to {-td-map::%g%}
	set {-mtag} to "&aValley"
	if {-m} is 2:
		set {-mtag} to "&6Canyon"
	else if {-m} is 3:
		set {-mtag} to "&bCitadel"
	else if {-m} is 4:
		set {-mtag} to "&2Swamp"
	else if {-m} is 5:
		set {-mtag} to "&dRift"
	else if {-m} is 6:
		set {-mtag} to "&3Nexus"
	set {-pcnt} to size of {-td-team::%g%::*}
	set {-tstr} to "%{-mtag}% &7[%{-sp}%&7]"
	if {-pcnt} > 1:
		set {-tstr} to "%{-mtag}% &d%{-pcnt}%p &7[%{-sp}%&7]"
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

# --- War Beacon Buff Recalculation (#9: Path A Imperial Banner / Path B Targeting Radar) ---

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
	set {-td-tmp-pname} to "&aFirst"
	if prio is 2:
		set {-td-tmp-pname} to "&cMax HP"
	else if prio is 3:
		set {-td-tmp-pname} to "&eWeakest"
	else if prio is 4:
		set {-td-tmp-pname} to "&bFastest"

function TdLoadEvoMeta(tt: number):
	if tt is 1:
		set {-ea-name} to "Barrage 5A"
		set {-ea-desc} to "&fFires at &e2 different%nl%&ftargets simultaneously"
		set {-ea-short} to "Barrage (2 targets)"
		set {-eb-name} to "Piercer 5B"
		set {-eb-desc} to "&f+65%% dmg, pierces%nl%&bshield/dodge &f+ vs fast"
		set {-eb-short} to "Piercer (anti-shield/dodge)"
	else if tt is 2:
		set {-ea-name} to "Napalm 5A"
		set {-ea-desc} to "&fMassive blast +%nl%&6lingering burn"
		set {-ea-short} to "Napalm (splash + burn)"
		set {-eb-name} to "Cluster 5B"
		set {-eb-desc} to "&fx1.45 blast dmg +%nl%&bconcussion (2t stun)"
		set {-eb-short} to "Cluster (x1.45 + stun)"
	else if tt is 3:
		set {-ea-name} to "Deep Freeze 5A"
		set {-ea-desc} to "&f55%% slow +%nl%&b18%% mob freeze"
		set {-ea-short} to "Deep Freeze (55%% slow+freeze)"
		set {-eb-name} to "Brittle Ice 5B"
		set {-eb-desc} to "&fAll towers deal%nl%&b+30%% dmg to chilled!"
		set {-eb-short} to "Brittle Ice (+30%% dmg)"
	else if tt is 4:
		set {-ea-name} to "Annihilator 5A"
		set {-ea-desc} to "&fx2.2 vs Bosses +%nl%&d5%% of target max HP"
		set {-ea-short} to "Annihilator (x2.2 Bosses)"
		set {-eb-name} to "Singularity 5B"
		set {-eb-desc} to "&fArcane AoE blast +%nl%&bknocks mob back!"
		set {-eb-short} to "Singularity (splash+knock)"
	else if tt is 5:
		set {-ea-name} to "Chain Storm 5A"
		set {-ea-desc} to "&fChains to &e6 targets&f +%nl%&690%% dmg & micro-stun"
		set {-ea-short} to "Storm (6 targets + stun)"
		set {-eb-name} to "Superconductor 5B"
		set {-eb-desc} to "&fx1.8 dmg (2 targets) +%nl%&bstrips shield & regen!"
		set {-eb-short} to "Supercond. (strips shield)"
	else if tt is 6:
		set {-ea-name} to "Executioner 5A"
		set {-ea-desc} to "&f45%% crit (x2.5) +%nl%&cExecute <22%% HP"
		set {-ea-short} to "Executioner (crit + Execute)"
		set {-eb-name} to "Gauss Caliber 5B"
		set {-eb-desc} to "&f+35 range, x2.05 dmg%nl%&b100%% armor pierce"
		set {-eb-short} to "Gauss (+35 rng, pierce)"
	else if tt is 7:
		set {-ea-name} to "Pandemic 5A"
		set {-ea-desc} to "&fContagious poison cloud%nl%&ahits all nearby foes"
		set {-ea-short} to "Pandemic (AoE plague)"
		set {-eb-name} to "Bio-Blast 5B"
		set {-eb-desc} to "&fx1.5 acid + &bcorpse%nl%&bexplosion &fon mob death!"
		set {-eb-short} to "Bio-Blast (corpse blast)"
	else if tt is 8:
		set {-ea-name} to "Golden Palace 5A"
		set {-ea-desc} to "&6+185g &fper wave +%nl%&c+1 HP &fto your base!"
		set {-ea-short} to "Palace (+185g & +1 HP)"
		set {-eb-name} to "Central Bank 5B"
		set {-eb-desc} to "&6+130g &f+ &b12%% interest%nl%&7(up to +290g per wave!)"
		set {-eb-short} to "Central Bank (+130g+12%%)"
	else:
		set {-ea-name} to "Imperial Banner 5A"
		set {-ea-desc} to "&d+55%% dmg&f, faster%nl%&ffire rate & &6+25g/wave"
		set {-ea-short} to "Banner (+55%% dmg, speed)"
		set {-eb-name} to "Targeting Radar 5B"
		set {-eb-desc} to "&b+38%% dmg, +22%% range%nl%&f& true-strike vs dodge!"
		set {-eb-short} to "Radar (+38%% dmg, +22%% rng)"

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
	set {-tname} to "&eBallista"
	set {-bdmg} to 15
	if {-tt} is 2:
		set {-tex} to "td:textures/gui/tower_cannon.png"
		set {-tname} to "&6Mortar"
		set {-bdmg} to 36
	else if {-tt} is 3:
		set {-tex} to "td:textures/gui/tower_frost.png"
		set {-tname} to "&bCryo-Obelisk"
		set {-bdmg} to 8
	else if {-tt} is 4:
		set {-tex} to "td:textures/gui/tower_mage.png"
		set {-tname} to "&dArcane Spire"
		set {-bdmg} to 32
	else if {-tt} is 5:
		set {-tex} to "td:textures/gui/tower_tesla.png"
		set {-tname} to "&bPlasma Tesla"
		set {-bdmg} to 20
	else if {-tt} is 6:
		set {-tex} to "td:textures/gui/tower_sniper.png"
		set {-tname} to "&cRailgun"
		set {-bdmg} to 56
	else if {-tt} is 7:
		set {-tex} to "td:textures/gui/tower_poison.png"
		set {-tname} to "&aPlague Reactor"
		set {-bdmg} to 12
	else if {-tt} is 8:
		set {-tex} to "td:textures/gui/tower_farm.png"
		set {-tname} to "&6Royal Mint"
		set {-bdmg} to 0
	else if {-tt} is 9:
		set {-tex} to "td:textures/gui/tower_buffer.png"
		set {-tname} to "&dWar Beacon"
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
			set {-st} to "&b&l✦5B"
		else:
			set {-st} to "&6&l✦5A"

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
		set {-pstr} to "%nl%&8▪ &7Target [T]: %{-td-tmp-pname}%"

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
		set {-stat} to "&8▪ &7Income: &6+%{-inc}%g/wave"
		if {-tl} >= 5 and {-tevo} is 2:
			set {-stat} to "&8▪ &7Income: &6+130g &b+ 12%% interest"
	else if {-tt} is 9:
		set {-bpct} to 18 + ({-tl} - 1) * 8
		if {-tl} >= 5:
			if {-tevo} is 2:
				set {-bpct} to 38
			else:
				set {-bpct} to 55
		set {-stat} to "&8▪ &7Buff Aura: &d+%{-bpct}%% dmg &8| &7Radius: &b%{-rng}%"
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
			set {-bstr} to " &d(+%{-bp}%% Beacon)"
		if {-tt} is 3:
			set {-stat} to "&8▪ &7Aura: &b%{-cdmg}% &8| &7Radius: &b%{-rng}%%{-bstr}%"
		else:
			set {-stat} to "&8▪ &7Damage: &f%{-cdmg}% &8| &7Range: &b%{-rng}%%{-bstr}%%{-pstr}%"

	if {-tl} >= 5:
		set {-evod} to {-ea-short}
		if {-tevo} is 2:
			set {-evod} to {-eb-short}
		if {-tt} < 8 and {-tt} is not 3:
			set {-act} to "&6✦ %{-evod}% &8| &bLMB: Cycle target &8| &cX: +%{-ref}%g"
		else:
			set {-act} to "&6✦ %{-evod}% &8| &cX: +%{-ref}%g"
	else if {-tl} is 4:
		set {-act} to "&6▶ LMB: Choose ✦5A / ✦5B branch (570g) &8| &cX: +%{-ref}%g"
	else:
		set {-up} to 95
		if {-tl} is 2:
			set {-up} to 210
		else if {-tl} is 3:
			set {-up} to 360
		set {-nl} to {-tl} + 1
		set {-act} to "&a▶ LMB: Lv.%{-nl}% &6(%{-up}%g) &8| &cX: +%{-ref}%g"

	set {-tip} to "&b&l▍ %{-tname}% %{-st}% &8[Lv.%{-tl}%]%nl%%{-stat}%%nl%&8▪ &7Owner: &f%{-own}%%nl%%{-act}%"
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
#  MAIN MENU: 6 HD MAPS, ENDLESS MODE, LEADERBOARD & WIKI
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
		text "&b&l✦ &f&lTOWER DEFENSE &b&lULTRA HD v6 &b&l✦" at 0 -115 anchor center shadow layer 2
		text "&76 Maps (Teleporters!) | 18 5★ Evolutions + Target Priorities | Endless Mode ∞" at 0 -94 anchor center shadow scale 0.92 layer 2

		# 6 HD map preview cards + smooth selection indicator
		box at -180 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at -108 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at -36 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at 36 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at 108 -44 size 68x52 anchor center color #CC162032 border #3338BDF8 radius 5 shadow layer 1
		box at 180 -44 size 68x52 anchor center color #CC162032 border #6606B6D4 radius 5 shadow layer 1
		box at -180 -15 size 62x2 anchor center color #FF22C55E radius 1 id map_sel layer 3

		image "td:textures/gui/map_valley.png" at -180 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 1) keep open tooltip "&a&l1. Emerald Valley%nl%&8▪ &7Route: Classic S-Path%nl%&8▪ &7All build tiles open%nl%&a✦ Bonus: &f+20 starting gold"
		text "&a1.Valley" at -180 -5 anchor center shadow scale 0.85 layer 2 id m_lbl1

		image "td:textures/gui/map_volcano.png" at -108 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 2) keep open tooltip "&6&l2. Lava Canyon%nl%&8▪ &7Route: Double Zigzag%nl%&6✦ Perk: &f+10% tower damage%nl%&c⚠ Threat: &fenemies move 8% faster"
		text "&72.Canyon" at -108 -5 anchor center shadow scale 0.85 layer 2 id m_lbl2

		image "td:textures/gui/map_ice.png" at -36 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 3) keep open tooltip "&b&l3. Ice Citadel%nl%&8▪ &7Route: Arctic Serpentine%nl%&b✦ Perk: &f+12% range for all towers"
		text "&73.Citadel" at -36 -5 anchor center shadow scale 0.85 layer 2 id m_lbl3

		image "td:textures/gui/map_swamp.png" at 36 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 4) keep open tooltip "&2&l4. Cursed Swamp%nl%&c⚠ 18 quagmire tiles (unbuildable!)%nl%&6✦ Bonus: &f+20% gold per mob kill%nl%&c⚠ Threat: &f+15% HP for all enemies"
		text "&74.Swamp" at 36 -5 anchor center shadow scale 0.85 layer 2 id m_lbl4

		image "td:textures/gui/map_void.png" at 108 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 5) keep open tooltip "&d&l5. Sky Rift &c[HARDCORE!]%nl%&c⚠ Short assault path + 30 void chasms!%nl%&c⚠ Enemies: +20% HP and +15% speed%nl%&d✦ Reward: &fx1.5 leaderboard score"
		text "&75.Rift" at 108 -5 anchor center shadow scale 0.85 layer 2 id m_lbl5

		image "td:textures/gui/map_nexus.png" at 180 -46 size 62x31 texture 896x448 anchor center hover_scale 1.08 layer 2 run TdPickMap(player, 6) keep open tooltip "&3&l6. Chrono-Nexus &b[TELEPORTERS!]%nl%&b🌀 Route: 3 islands + 2 portal pairs (A & B)%nl%&8▪ &7Central Base! Warp clears slow & heals 5% HP%nl%&b✦ Bonus: &f+12% dmg, +8% range, x1.4 score%nl%&c⚠ Threat: &f+12% enemy HP + 19 rifts"
		text "&b6.Nexus" at 180 -5 anchor center shadow scale 0.85 layer 2 id m_lbl6

		# Campaign difficulty / Endless mode block (4 buttons)
		box at 0 52 size 436x72 anchor center color #AA111827 border #2238BDF8 radius 6 layer 1
		text "&b&lCAMPAIGN DIFFICULTY & MODE" at 0 24 anchor center shadow layer 2
		button "&aEasy (10w)" at -154 43 size 96x20 anchor center layer 2 run TdPickDiff(player, 1) keep open tooltip "&aEasy Mode%nl%&8▪ &710 waves | 2 bosses | 15 HP | 140g"
		button "&eMedium (20w)" at -51 43 size 98x20 anchor center layer 2 run TdPickDiff(player, 2) keep open tooltip "&eMedium Mode%nl%&8▪ &720 waves | 4 bosses | 10 HP | 120g"
		button "&cHard (30w)" at 52 43 size 98x20 anchor center layer 2 run TdPickDiff(player, 3) keep open tooltip "&cHard Mode%nl%&8▪ &730 waves | 6 bosses | 8 HP | 110g"
		button "&d&l∞ Endless" at 156 43 size 100x20 anchor center layer 2 run TdPickDiff(player, 4) keep open tooltip "&d&l∞ Endless Survival!%nl%&8▪ &7Waves keep coming forever (1..∞)%nl%&8▪ &7Boss every 5 waves + threat scaling%nl%&8▪ &7Start: 10 HP | 125g | x1.25 score!"

		text "&7Selected: &aValley &7| &eMedium" at 0 68 anchor center shadow scale 0.92 layer 2 id menu_info
		text "&dTeam (1/4): &f%p% &8| &7Co-op: &e/td coop <name>" at 0 80 anchor center shadow scale 0.88 layer 2 id menu_team
		button "&a&l▶ PLAY" at -136 107 size 132x22 anchor center layer 2 run TdStartGame(player) keep open hover_sound block.amethyst_block.chime hover_volume 0.45 hover_pitch 1.25
		button "&6&l🏆 LEADERBOARD" at 6 107 size 126x22 anchor center layer 2 run TdOpenTopGui(player) keep open hover_sound ui.button.click hover_volume 0.35 hover_pitch 1.3 tooltip "&6Open Hall of Fame with 3D Champion Podium!"
		button "&b&l📖 ENCYCLOPEDIA" at 142 107 size 126x22 anchor center layer 2 run TdOpenWikiGui(player, 1, 1) keep open hover_sound ui.button.click hover_volume 0.35 hover_pitch 1.35 tooltip "&bEncyclopedia of all 9 towers (5A/5B paths)%nl%&band Bestiary of all 16 enemies & bosses!"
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
	set text of screen element "m_lbl1" for p to "&71.Valley"
	set text of screen element "m_lbl2" for p to "&72.Canyon"
	set text of screen element "m_lbl3" for p to "&73.Citadel"
	set text of screen element "m_lbl4" for p to "&74.Swamp"
	set text of screen element "m_lbl5" for p to "&75.Rift"
	set text of screen element "m_lbl6" for p to "&76.Nexus"
	set {-mn} to "&aValley (+20g)"
	if {-m} is 1:
		set text of screen element "m_lbl1" for p to "&a&l▶ 1.Valley"
		animate screen "map_sel" for p to -180 -15 in 4 ticks
	else if {-m} is 2:
		set {-mn} to "&6Canyon (+10% dmg, +8% spd)"
		set text of screen element "m_lbl2" for p to "&6&l▶ 2.Canyon"
		animate screen "map_sel" for p to -108 -15 in 4 ticks
	else if {-m} is 3:
		set {-mn} to "&bCitadel (+12% range)"
		set text of screen element "m_lbl3" for p to "&b&l▶ 3.Citadel"
		animate screen "map_sel" for p to -36 -15 in 4 ticks
	else if {-m} is 4:
		set {-mn} to "&2Swamp (+20% gold, +15% HP)"
		set text of screen element "m_lbl4" for p to "&2&l▶ 4.Swamp"
		animate screen "map_sel" for p to 36 -15 in 4 ticks
	else if {-m} is 5:
		set {-mn} to "&dRift (HARDCORE, x1.5 pts)"
		set text of screen element "m_lbl5" for p to "&d&l▶ 5.Rift"
		animate screen "map_sel" for p to 108 -15 in 4 ticks
	else:
		set {-mn} to "&3Chrono-Nexus (PORTALS, x1.4 pts)"
		set text of screen element "m_lbl6" for p to "&b&l▶ 6.Nexus"
		animate screen "map_sel" for p to 180 -15 in 4 ticks
	set {-dn} to "&eMedium (20 waves)"
	if {-d} is 1:
		set {-dn} to "&aEasy (10 waves)"
	else if {-d} is 3:
		set {-dn} to "&cHard (30 waves)"
	else if {-d} is 4:
		set {-dn} to "&d&l∞ Endless Mode"
	set text of screen element "menu_info" for p to "&7Map: %{-mn}% &8| %{-dn}%"
	set {-pcnt} to size of {-td-team::%p%::*}
	set {-names} to join {-td-team::%p%::*} with ", "
	set text of screen element "menu_team" for p to "&dTeam (%{-pcnt}%/4): &f%{-names}% &8| &7Co-op: &e/td coop <name>"

# ==========================================================
#  HALL OF FAME GUI: 3D TOP-3 PODIUM & TOP-12 LEADERBOARD
# ==========================================================

function TdOpenTopGui(p: player):
	TdOnLeave(p)
	loop 12 times:
		set {-k} to %loop-number%
		set {-lbt::%{-k}%} to "&8— Open Slot —"
		set {-lbr::%{-k}%} to "&80 pts"
		set {-lbh::%{-k}%} to "MHF_Question"
		set {-lbm::%{-k}%} to "&7Play a match in /td to claim this spot!"

	set {-p1-skin} to "MHF_Question"
	set {-p2-skin} to "MHF_Question"
	set {-p3-skin} to "MHF_Question"
	set {-p1-lbl} to "&7Empty"
	set {-p2-lbl} to "&7Empty"
	set {-p3-lbl} to "&7Empty"
	set {-p1-sc} to "&8—"
	set {-p2-sc} to "&8—"
	set {-p3-sc} to "&8—"

	set {-my-rank} to 0
	set {-my-sc} to 0
	if {td::lb::%p%} is set:
		set {-my-sc} to {td::lb::%p%}
	set {-my-meta} to "&7No matches played"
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
				set {-meta} to "&7TD Campaign"
				if {td::lb_meta::%{-who}%} is set:
					set {-meta} to {td::lb_meta::%{-who}%}
				set {-lbt::%{-idx}%} to "&f%{-who}% &8• %{-meta}%"
				set {-lbr::%{-idx}%} to "&a%{-val}% pts"
				set {-lbh::%{-idx}%} to {-who}
				set {-lbm::%{-idx}%} to "&e#%{-idx}% &f%{-who}%%nl%&8▪ &7Best: &a%{-val}% pts%nl%&8▪ &7Details: %{-meta}%"
				if {-idx} is 1:
					set {-p1-skin} to {-who}
					set {-p1-lbl} to "&6&l👑 %{-who}%"
					set {-p1-sc} to "&e%{-val}% pts"
				else if {-idx} is 2:
					set {-p2-skin} to {-who}
					set {-p2-lbl} to "&f🥈 %{-who}%"
					set {-p2-sc} to "&b%{-val}% pts"
				else if {-idx} is 3:
					set {-p3-skin} to {-who}
					set {-p3-lbl} to "&6🥉 %{-who}%"
					set {-p3-sc} to "&6%{-val}% pts"

	set {-my-line} to "&7Your Best: &8no records yet"
	if {-my-rank} > 0:
		set {-my-line} to "&7You: &e#%{-my-rank}% &8| &a%{-my-sc}% pts &8(%{-my-meta}%&8)"

	open screen "Tower Defense" to p:
		box at 0 0 size 460x262 anchor center color #F0080D1A gradient #F0111C34 border #FFFACC15 border_width 1 radius 10 shadow blur layer 0
		box at 0 -115 size 448x22 anchor center color #FFB45309 to #FF7C3AED horizontal radius 6 layer 1
		text "&6&l🏆 TOWER DEFENSE HALL OF FAME — TOP STRATEGISTS 🏆" at 0 -115 anchor center shadow layer 2
		button "◀ Menu" at -192 -115 size 62x16 anchor center layer 3 run TdOpenMenu(player) keep open
		button "📖 Encyclopedia" at 178 -115 size 88x16 anchor center layer 3 run TdOpenWikiGui(player, 1, 1) keep open

		# Left panel: 3D Top-3 Champions Podium + player card
		box at -118 8 size 206x212 anchor center color #CC0D1526 border #44FACC15 radius 7 layer 1
		text "&e&l✦ CHAMPIONS PODIUM ✦" at -118 -87 anchor center shadow scale 0.9 layer 2

		# Pedestals #2 (left), #1 (center, taller!), #3 (right)
		box at -176 34 size 56x28 anchor center color #CC334155 border #AACBD5E1 radius 4 layer 2
		box at -118 26 size 62x44 anchor center color #CC78350F gradient #CCB45309 border #FFFACC15 radius 4 layer 2
		box at -60 38 size 56x20 anchor center color #CC431407 border #AAD97706 radius 4 layer 2

		player "%{-p2-skin}%" at -176 -16 size 46x72 anchor center scale 28 look cursor walk hover_scale 1.06 layer 4 tooltip "&f🥈 2nd Place: %{-p2-lbl}%%nl%&7Score: %{-p2-sc}%"
		player "%{-p1-skin}%" at -118 -30 size 54x84 anchor center scale 33 look cursor walk helmet golden_helmet weapon diamond_sword hover_scale 1.08 layer 5 tooltip "&6👑 Champion #1: %{-p1-lbl}%%nl%&7Score: %{-p1-sc}%"
		player "%{-p3-skin}%" at -60 -10 size 44x68 anchor center scale 26 look cursor walk hover_scale 1.06 layer 4 tooltip "&6🥉 3rd Place: %{-p3-lbl}%%nl%&7Score: %{-p3-sc}%"

		text "%{-p2-lbl}%" at -176 26 anchor center shadow scale 0.68 layer 6
		text "%{-p2-sc}%" at -176 38 anchor center shadow scale 0.65 layer 6
		text "%{-p1-lbl}%" at -118 14 anchor center shadow scale 0.75 layer 6
		text "%{-p1-sc}%" at -118 28 anchor center shadow scale 0.72 layer 6
		text "&6&l#1" at -118 40 anchor center shadow scale 0.8 layer 6
		text "%{-p3-lbl}%" at -60 33 anchor center shadow scale 0.68 layer 6
		text "%{-p3-sc}%" at -60 43 anchor center shadow scale 0.62 layer 6

		# Personal player card at bottom left
		box at -118 82 size 194x46 anchor center color #DD090F1D border #4438BDF8 radius 5 layer 2
		player "%p%" at -194 82 size 26x38 anchor center scale 17 look cursor layer 4
		text "&b&lYOUR PERSONAL PROFILE" at -106 68 anchor center shadow scale 0.78 layer 3
		text "%{-my-line}%" at -106 82 anchor center shadow scale 0.72 layer 3
		text "&8Scores save in both Solo & Co-op!" at -106 95 anchor center shadow scale 0.66 layer 3

		# Right panel: Full Top-12 list with head skins and badges
		box at 107 8 size 230x212 anchor center color #CC0D1526 border #4438BDF8 radius 7 layer 1
		list vertical at 107 8 size 222x204 anchor center row_height 20 spacing 2 header "&e&l📋 TOP-12 PLAYER RANKINGS" align left background #55070B14 border #2238BDF8 scrollbar layer 3 id lb_list:
			row "%{-lbt::1}%" head "%{-lbh::1}%" badge "#1" badge_color #FACC15 right "%{-lbr::1}%" tooltip "%{-lbm::1}%" hover_sound block.note_block.chime volume 0.35 pitch 1.5
			row "%{-lbt::2}%" head "%{-lbh::2}%" badge "#2" badge_color #CBD5E1 right "%{-lbr::2}%" tooltip "%{-lbm::2}%" hover_sound block.note_block.hat volume 0.3 pitch 1.35
			row "%{-lbt::3}%" head "%{-lbh::3}%" badge "#3" badge_color #D97706 right "%{-lbr::3}%" tooltip "%{-lbm::3}%" hover_sound block.note_block.hat volume 0.3 pitch 1.28
			separator "&8Challengers"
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
#  ENCYCLOPEDIA GUI: 9 TOWERS (5A/5B PATHS) & 16 ENEMIES/BOSSES
# ==========================================================

function TdOpenWikiGui(p: player, tab: number, idx: number):
	TdOnLeave(p)
	set {-td-wtab::%p%} to tab
	set {-td-widx::%p%} to idx
	if tab is 1:
		open screen "Tower Defense" to p:
			box at 0 0 size 460x262 anchor center color #F0080D1A gradient #F0101B32 border #FF38BDF8 border_width 1 radius 10 shadow blur layer 0
			box at 0 -115 size 448x22 anchor center color #FF0284C7 to #FF4F46E5 horizontal radius 6 layer 1
			text "&b&l📖 TD ENCYCLOPEDIA — TOWER ARSENAL & EVOLUTIONS" at 0 -115 anchor center shadow scale 0.92 layer 2
			button "◀ Menu" at -192 -115 size 62x16 anchor center layer 3 run TdOpenMenu(player) keep open
			button "🏆 Top" at 196 -115 size 54x16 anchor center layer 3 run TdOpenTopGui(player) keep open

			# Tab switcher (Towers / Enemy Bestiary)
			button "&b&l▸ 🏰 Towers & 5★ (9)" at -64 -91 size 124x16 anchor center layer 3 run TdOpenWikiGui(player, 1, 1) keep open
			button "&7👾 Enemy Bestiary (16)" at 68 -91 size 132x16 anchor center layer 3 run TdOpenWikiGui(player, 2, 1) keep open

			# Left dossier card for selected tower
			box at -110 17 size 222x194 anchor center color #CC0D1526 border #5538BDF8 radius 7 layer 1
			box at -188 -46 size 46x46 anchor center color #EE132038 border #AA38BDF8 radius 6 layer 2
			image "td:textures/gui/tower_archer.png" at -188 -46 size 36x36 texture 64x64 anchor center layer 3 id wk_ico
			text "&e&lElven Ballista" at -90 -58 anchor center shadow scale 0.92 layer 3 id wk_title
			text "&7Role: Rapid-fire Marksman" at -90 -44 anchor center shadow scale 0.76 layer 3 id wk_role
			text "&6Cost: 50g &8| &7Upgrades: &e95/210/360/570g" at -90 -31 anchor center shadow scale 0.72 layer 3 id wk_cost

			box at -110 -8 size 208x22 anchor center color #AA090E1A border #3338BDF8 radius 4 layer 2
			text "&7Base: Dmg 15 | CD 0.4s | Range 78" at -110 -8 anchor center shadow scale 0.76 layer 3 id wk_stats

			# Two 5A & 5B specialization cards
			box at -110 30 size 208x42 anchor center color #CC17150B border #AAEAB308 radius 5 layer 2
			text "&6&l✦ Branch 5A: Barrage" at -110 16 anchor center shadow scale 0.8 layer 3 id wk_ha
			text "&fShoots 2 different targets simultaneously" at -110 34 anchor center shadow scale 0.72 layer 3 id wk_da

			box at -110 78 size 208x42 anchor center color #CC0B1824 border #AA06B6D4 radius 5 layer 2
			text "&b&l✦ Branch 5B: Piercer" at -110 64 anchor center shadow scale 0.8 layer 3 id wk_hb
			text "&f+65% dmg, pierces shield/dodge + vs fast" at -110 82 anchor center shadow scale 0.72 layer 3 id wk_db

			# Right list of all 9 towers with live hover
			box at 116 17 size 216x194 anchor center color #CC0D1526 border #4438BDF8 radius 7 layer 1
			list vertical at 116 17 size 208x186 anchor center row_height 22 spacing 2 header "&b&l🏰 ALL TOWERS (Hover to inspect)" align left background #55070B14 border #2238BDF8 select scrollbar layer 3 id wk_list:
				row "&e1. Ballista" icon "td:textures/gui/tower_archer.png" right "&650g" hover_sound block.note_block.hat volume 0.3 pitch 1.2 on_hover TdWikiHover(player, 1, 1) run TdWikiSelect(player, 1, 1) keep open
				row "&62. Vulcan Mortar" icon "td:textures/gui/tower_cannon.png" right "&695g" hover_sound block.note_block.hat volume 0.3 pitch 1.24 on_hover TdWikiHover(player, 1, 2) run TdWikiSelect(player, 1, 2) keep open
				row "&b3. Cryo-Obelisk" icon "td:textures/gui/tower_frost.png" right "&685g" hover_sound block.note_block.hat volume 0.3 pitch 1.28 on_hover TdWikiHover(player, 1, 3) run TdWikiSelect(player, 1, 3) keep open
				row "&d4. Arcane Spire" icon "td:textures/gui/tower_mage.png" right "&6130g" hover_sound block.note_block.hat volume 0.3 pitch 1.32 on_hover TdWikiHover(player, 1, 4) run TdWikiSelect(player, 1, 4) keep open
				row "&b5. Plasma Tesla" icon "td:textures/gui/tower_tesla.png" right "&6115g" hover_sound block.note_block.hat volume 0.3 pitch 1.36 on_hover TdWikiHover(player, 1, 5) run TdWikiSelect(player, 1, 5) keep open
				row "&c6. Falcon Railgun" icon "td:textures/gui/tower_sniper.png" right "&6150g" hover_sound block.note_block.hat volume 0.3 pitch 1.4 on_hover TdWikiHover(player, 1, 6) run TdWikiSelect(player, 1, 6) keep open
				row "&a7. Plague Reactor" icon "td:textures/gui/tower_poison.png" right "&6105g" hover_sound block.note_block.hat volume 0.3 pitch 1.44 on_hover TdWikiHover(player, 1, 7) run TdWikiSelect(player, 1, 7) keep open
				row "&68. Royal Mint" icon "td:textures/gui/tower_farm.png" right "&6140g" hover_sound block.note_block.hat volume 0.3 pitch 1.48 on_hover TdWikiHover(player, 1, 8) run TdWikiSelect(player, 1, 8) keep open
				row "&d9. War Beacon" icon "td:textures/gui/tower_buffer.png" right "&6125g" hover_sound block.note_block.hat volume 0.3 pitch 1.52 on_hover TdWikiHover(player, 1, 9) run TdWikiSelect(player, 1, 9) keep open
	else:
		open screen "Tower Defense" to p:
			box at 0 0 size 460x262 anchor center color #F0080D1A gradient #F01B1028 border #FFC084FC border_width 1 radius 10 shadow blur layer 0
			box at 0 -115 size 448x22 anchor center color #FF9333EA to #FFDC2626 horizontal radius 6 layer 1
			text "&d&l👾 TD BESTIARY — 16 ENEMY TYPES & BOSSES" at 0 -115 anchor center shadow scale 0.92 layer 2
			button "◀ Menu" at -192 -115 size 62x16 anchor center layer 3 run TdOpenMenu(player) keep open
			button "🏆 Top" at 196 -115 size 54x16 anchor center layer 3 run TdOpenTopGui(player) keep open

			button "&7🏰 Towers & 5★ (9)" at -64 -91 size 124x16 anchor center layer 3 run TdOpenWikiGui(player, 1, 1) keep open
			button "&d&l▸ 👾 Enemy Bestiary (16)" at 68 -91 size 132x16 anchor center layer 3 run TdOpenWikiGui(player, 2, 1) keep open

			# Left mob/boss dossier card
			box at -110 17 size 222x194 anchor center color #CC120D24 border #55C084FC radius 7 layer 1
			box at -188 -46 size 46x46 anchor center color #EE1A1230 border #AAC084FC radius 6 layer 2
			image "td:textures/gui/mob_slime.png" at -188 -46 size 36x36 texture 64x64 anchor center layer 3 id wk_ico
			text "&a&lGreen Slime" at -90 -58 anchor center shadow scale 0.92 layer 3 id wk_title
			text "&7Class: Basic Footman" at -90 -44 anchor center shadow scale 0.76 layer 3 id wk_role
			text "&7Base Dmg: &c-1 HP &8| &7Bounty: &6Standard" at -90 -31 anchor center shadow scale 0.72 layer 3 id wk_cost

			box at -110 -8 size 208x22 anchor center color #AA090E1A border #33C084FC radius 4 layer 2
			text "&7HP Mult: x1.00 | Speed: Normal" at -110 -8 anchor center shadow scale 0.76 layer 3 id wk_stats

			box at -110 30 size 208x42 anchor center color #CC1A1026 border #AAEF4444 radius 5 layer 2
			text "&c&l⚠ TRAITS & THREAT" at -110 16 anchor center shadow scale 0.8 layer 3 id wk_ha
			text "&fNo special resistances" at -110 34 anchor center shadow scale 0.72 layer 3 id wk_da

			box at -110 78 size 208x42 anchor center color #CC0C1D18 border #AA22C55E radius 5 layer 2
			text "&a&l💡 HOW TO COUNTER (STRATEGY)" at -110 64 anchor center shadow scale 0.8 layer 3 id wk_hb
			text "&fAny starter towers; save up for a Mint" at -110 82 anchor center shadow scale 0.72 layer 3 id wk_db

			# Right list of all 16 enemies & bosses
			box at 116 17 size 216x194 anchor center color #CC120D24 border #44C084FC radius 7 layer 1
			list vertical at 116 17 size 208x186 anchor center row_height 20 spacing 2 header "&d&l👾 ALL MOBS & BOSSES (16)" align left background #55070B14 border #22C084FC select scrollbar layer 3 id wk_list:
				row "&a1. Green Slime" icon "td:textures/gui/mob_slime.png" right "&7x1.0 HP" hover_sound block.note_block.hat volume 0.28 pitch 1.2 on_hover TdWikiHover(player, 2, 1) run TdWikiSelect(player, 2, 1) keep open
				row "&e2. Goblin Raider" icon "td:textures/gui/mob_goblin.png" badge "FAST" badge_color #EAB308 hover_sound block.note_block.hat volume 0.28 pitch 1.25 on_hover TdWikiHover(player, 2, 2) run TdWikiSelect(player, 2, 2) keep open
				row "&23. Battle Orc" icon "td:textures/gui/mob_orc.png" right "&7x1.18 HP" hover_sound block.note_block.hat volume 0.28 pitch 1.15 on_hover TdWikiHover(player, 2, 3) run TdWikiSelect(player, 2, 3) keep open
				row "&c4. Cave Spider" icon "td:textures/gui/mob_spider.png" badge "SWARM" badge_color #EF4444 hover_sound block.note_block.hat volume 0.28 pitch 1.3 on_hover TdWikiHover(player, 2, 4) run TdWikiSelect(player, 2, 4) keep open
				row "&75. Dark Knight" icon "td:textures/gui/mob_knight.png" right "&7x1.38 HP" hover_sound block.note_block.hat volume 0.28 pitch 1.1 on_hover TdWikiHover(player, 2, 5) run TdWikiSelect(player, 2, 5) keep open
				row "&b6. Phantom Ghost" icon "td:textures/gui/mob_ghost.png" badge "FAST" badge_color #38BDF8 hover_sound block.note_block.hat volume 0.28 pitch 1.35 on_hover TdWikiHover(player, 2, 6) run TdWikiSelect(player, 2, 6) keep open
				row "&57. Necromancer" icon "td:textures/gui/mob_necromancer.png" badge "REGEN" badge_color #A855F7 hover_sound block.note_block.hat volume 0.28 pitch 1.2 on_hover TdWikiHover(player, 2, 7) run TdWikiSelect(player, 2, 7) keep open
				row "&68. Blaze" icon "td:textures/gui/mob_blaze.png" badge "IMMUNE" badge_color #F97316 hover_sound block.note_block.hat volume 0.28 pitch 1.25 on_hover TdWikiHover(player, 2, 8) run TdWikiSelect(player, 2, 8) keep open
				row "&d9. Shadow Assassin" icon "td:textures/gui/mob_assassin.png" badge "DODGE" badge_color #D946EF hover_sound block.note_block.hat volume 0.28 pitch 1.4 on_hover TdWikiHover(player, 2, 9) run TdWikiSelect(player, 2, 9) keep open
				row "&f10. Iron Golem" icon "td:textures/gui/mob_golem.png" badge "TANK" badge_color #64748B hover_sound block.note_block.hat volume 0.28 pitch 0.95 on_hover TdWikiHover(player, 2, 10) run TdWikiSelect(player, 2, 10) keep open
				row "&b11. Aegis Templar" icon "td:textures/gui/mob_paladin.png" badge "SHIELD" badge_color #0EA5E9 hover_sound block.note_block.hat volume 0.28 pitch 1.15 on_hover TdWikiHover(player, 2, 11) run TdWikiSelect(player, 2, 11) keep open
				row "&412. Ravager" icon "td:textures/gui/mob_ravager.png" badge "-2 HP" badge_color #DC2626 hover_sound block.note_block.hat volume 0.28 pitch 0.9 on_hover TdWikiHover(player, 2, 12) run TdWikiSelect(player, 2, 12) keep open
				row "&513. Voidwalker" icon "td:textures/gui/mob_voidwalker.png" badge "ELITE" badge_color #7C3AED hover_sound block.note_block.hat volume 0.28 pitch 1.3 on_hover TdWikiHover(player, 2, 13) run TdWikiSelect(player, 2, 13) keep open
				separator "&c☠ CAMPAIGN BOSSES"
				row "&c14. Archfiend" icon "td:textures/gui/mob_boss.png" badge "BOSS" badge_color #EF4444 hover_sound block.note_block.bass volume 0.35 pitch 0.9 on_hover TdWikiHover(player, 2, 14) run TdWikiSelect(player, 2, 14) keep open
				row "&b15. Frost Emperor" icon "td:textures/gui/mob_iceboss.png" badge "BOSS" badge_color #0284C7 hover_sound block.note_block.bass volume 0.35 pitch 0.85 on_hover TdWikiHover(player, 2, 15) run TdWikiSelect(player, 2, 15) keep open
				row "&416. Void Overlord" icon "td:textures/gui/mob_megaboss.png" badge "FINAL" badge_color #991B1B hover_sound block.note_block.bass volume 0.4 pitch 0.75 on_hover TdWikiHover(player, 2, 16) run TdWikiSelect(player, 2, 16) keep open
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
		set {-tit} to "&e&l1. Elven Ballista"
		set {-rol} to "&7Role: Rapid-fire Marksman"
		set {-cst} to "&6Cost: 50g &8| &7Upgrades: &e95/210/360/570g"
		set {-sts} to "&7Damage: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78"
		if idx is 2:
			set {-ico} to "td:textures/gui/tower_cannon.png"
			set {-tit} to "&6&l2. Vulcan Mortar"
			set {-rol} to "&7Role: Heavy Artillery (AoE)"
			set {-cst} to "&6Cost: 95g &8| &7Upgrades: &e95/210/360/570g"
			set {-sts} to "&7Damage: &f36 (Splash) &8| &7CD: &e1.0s &8| &7Range: &b74"
		else if idx is 3:
			set {-ico} to "td:textures/gui/tower_frost.png"
			set {-tit} to "&b&l3. Cryo-Obelisk"
			set {-rol} to "&7Role: Area Cryo Crowd-Control"
			set {-cst} to "&6Cost: 85g &8| &7Upgrades: &e95/210/360/570g"
			set {-sts} to "&7Aura: &b8 dmg + 40%% slow &8| &7Radius: &b76"
		else if idx is 4:
			set {-ico} to "td:textures/gui/tower_mage.png"
			set {-tit} to "&d&l4. Arcane Spire"
			set {-rol} to "&7Role: Arcane Elite Slayer"
			set {-cst} to "&6Cost: 130g &8| &7Upgrades: &e95/210/360/570g"
			set {-sts} to "&7Damage: &f32 (True-Hit) &8| &7CD: &a0.6s &8| &7Range: &b106"
		else if idx is 5:
			set {-ico} to "td:textures/gui/tower_tesla.png"
			set {-tit} to "&b&l5. Plasma Tesla"
			set {-rol} to "&7Role: Chain Lightning & Anti-Shield"
			set {-cst} to "&6Cost: 115g &8| &7Upgrades: &e95/210/360/570g"
			set {-sts} to "&7Damage: &f20 (3 targets) &8| &7CD: &a0.6s &8| &7Range: &b86"
		else if idx is 6:
			set {-ico} to "td:textures/gui/tower_sniper.png"
			set {-tit} to "&c&l6. Falcon Railgun"
			set {-rol} to "&7Role: Long-range Crit Sniper"
			set {-cst} to "&6Cost: 150g &8| &7Upgrades: &e95/210/360/570g"
			set {-sts} to "&7Damage: &f56 (25%% Crit) &8| &7CD: &e1.2s &8| &7Range: &b172"
		else if idx is 7:
			set {-ico} to "td:textures/gui/tower_poison.png"
			set {-tit} to "&a&l7. Plague Reactor"
			set {-rol} to "&7Role: Acid Damage-over-Time"
			set {-cst} to "&6Cost: 105g &8| &7Upgrades: &e95/210/360/570g"
			set {-sts} to "&7Damage: &f12 + Acid 10t &8| &7Range: &b80"
		else if idx is 8:
			set {-ico} to "td:textures/gui/tower_farm.png"
			set {-tit} to "&6&l8. Royal Mint"
			set {-rol} to "&7Role: Economy & Investments"
			set {-cst} to "&6Cost: 140g &8| &7Payback: &a~3-4 waves"
			set {-sts} to "&7Income: &6+28 / +50 / +80 / +120g &7per wave"
		else if idx is 9:
			set {-ico} to "td:textures/gui/tower_buffer.png"
			set {-tit} to "&d&l9. War Beacon"
			set {-rol} to "&7Role: Team Buffer for Nearby Towers"
			set {-cst} to "&6Cost: 125g &8| &7Empowers all towers nearby!"
			set {-sts} to "&7Aura: &d+18..42%% dmg &8| &7Radius: &b68+"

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

	# Tab 2: Bestiary of 16 enemies & bosses
	set {-ico} to "td:textures/gui/mob_slime.png"
	set {-tit} to "&a&lGreen Slime"
	set {-rol} to "&7Waves: 1, 14, 27... | Standard Foe"
	set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6Standard"
	set {-sts} to "&7Health: &ax1.00 &8| &7Speed: &fNormal (6.4)"
	set {-da} to "&fBasic enemy with no armor%nl%&for special abilities"
	set {-db} to "&fBallistas & an early &6Royal Mint%nl%&fwork great to ramp up economy"
	if idx is 2:
		set {-ico} to "td:textures/gui/mob_goblin.png"
		set {-tit} to "&e&lGoblin Raider"
		set {-rol} to "&7Waves: 2, 15, 28... | Sprinter"
		set {-sts} to "&7Health: &ex0.72 &8| &7Speed: &cHigh (+2.6!)"
		set {-da} to "&fRushes in a tight pack with a%nl%&fshort spawn interval (2 ticks)"
		set {-db} to "&bCryo-Obelisk &for &bFastest [T] &ftarget%nl%&fpriority on Ballista 5B!"
	else if idx is 3:
		set {-ico} to "td:textures/gui/mob_orc.png"
		set {-tit} to "&2&lBattle Orc"
		set {-rol} to "&7Waves: 3, 16, 29... | Infantry"
		set {-sts} to "&7Health: &ex1.18 &8| &7Speed: &fNormal"
		set {-da} to "&fSturdy melee vanguard%nl%&fwith increased HP pool"
		set {-db} to "&6Mortar &fand &aPlague Reactor%nl%&fmelt through tight formations"
	else if idx is 4:
		set {-ico} to "td:textures/gui/mob_spider.png"
		set {-tit} to "&c&lCave Spider"
		set {-rol} to "&7Waves: 4, 17, 30... | Fast Swarm"
		set {-sts} to "&7Health: &ex0.82 &8| &7Speed: &cFast (+2.2)"
		set {-da} to "&fSwift swarm — easily slips%nl%&fpast single-target snipers"
		set {-db} to "&bPlasma Tesla &f(chain lightning)%nl%&fand &6Mortar &fsplash"
	else if idx is 5:
		set {-ico} to "td:textures/gui/mob_knight.png"
		set {-tit} to "&7&lDark Knight"
		set {-rol} to "&7Waves: 5*, 18, 31... | Heavy Plate"
		set {-sts} to "&7Health: &cx1.38 &8| &7Speed: &7Slow (-0.6)"
		set {-da} to "&fImpressive health pool,%nl%&fshields faster foes behind it"
		set {-db} to "&dArcane Spire &fand &cMax HP [T]%nl%&ffocus on long-range towers"
	else if idx is 6:
		set {-ico} to "td:textures/gui/mob_ghost.png"
		set {-tit} to "&b&lPhantom Ghost"
		set {-rol} to "&7Waves: 6, 19, 32... | Phantom"
		set {-sts} to "&7Health: &ex0.88 &8| &7Speed: &bFast (+1.9)"
		set {-da} to "&fHigh movement speed%nl%&falong straight map lanes"
		set {-db} to "&bCryo-Obelisk 5B &f(+30%% dmg)%nl%&fpaired with Ballista 5A"
	else if idx is 7:
		set {-ico} to "td:textures/gui/mob_necromancer.png"
		set {-tit} to "&5&lNecromancer"
		set {-rol} to "&7Waves: 7, 20*, 33... | Dark Mage"
		set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6+4g bonus"
		set {-sts} to "&7Health: &ex1.12 &8| &dRegen: 3.5%% HP/tick!"
		set {-da} to "&dConstantly heals itself &fen route —%nl%&fweak poke damage won't finish it!"
		set {-db} to "&bTesla 5B (Superconductor) &fpermanently%nl%&fdisables regeneration!"
	else if idx is 8:
		set {-ico} to "td:textures/gui/mob_blaze.png"
		set {-tit} to "&6&lFire Blaze"
		set {-rol} to "&7Waves: 8, 21, 34... | Elemental"
		set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6+4g bonus"
		set {-sts} to "&7Health: &ex1.08 &8| &6Slow Immune!"
		set {-da} to "&6Complete immunity &fto Cryo-Obelisk%nl%&fslows and freezes!"
		set {-db} to "&cRailgun &fand &dArcane Spire &funder%nl%&fa War Beacon aura"
	else if idx is 9:
		set {-ico} to "td:textures/gui/mob_assassin.png"
		set {-tit} to "&d&lShadow Assassin"
		set {-rol} to "&7Waves: 9, 22, 35... | Rogue"
		set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6+5g bonus"
		set {-sts} to "&7Speed: &c+2.8 &8| &dDodge: 25%% vs arrows!"
		set {-da} to "&dDodges 25%% &fof standard shots%nl%&fand sprints past defenses!"
		set {-db} to "&bBeacon 5B (Radar)&f, &bBallista 5B&f,%nl%&dArcane&f, &bTesla &for &6Mortar &7(never miss!)"
	else if idx is 10:
		set {-ico} to "td:textures/gui/mob_golem.png"
		set {-tit} to "&f&lIron Golem"
		set {-rol} to "&7Waves: 10*, 23, 36... | Super-Tank"
		set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6+6g bonus"
		set {-sts} to "&7Health: &cx1.72! &8| &7Speed: &7Heavy (-1.3)"
		set {-da} to "&fMassive HP pool — soaks tower%nl%&fshots to shield runners"
		set {-db} to "&cRailgun 5A (Execute <22%% HP) &f&%nl%&bCryo-Obelisk 5B &f(+30%% dmg)"
	else if idx is 11:
		set {-ico} to "td:textures/gui/mob_paladin.png"
		set {-tit} to "&b&lAegis Templar"
		set {-rol} to "&7Waves: 11, 24, 37... | Shieldbearer"
		set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6+6g bonus"
		set {-sts} to "&7Health: &cx1.35 &8| &bEnergy Shield: -35%% dmg!"
		set {-da} to "&bAbsorbs 35%% &fof all direct damage%nl%&fwhile energy shield is active!"
		set {-db} to "&bTesla 5B &fstrips shield permanently!%nl%&bBallista 5B &f& &bRailgun 5B &fpierce shields!"
	else if idx is 12:
		set {-ico} to "td:textures/gui/mob_ravager.png"
		set {-tit} to "&4&lRavager"
		set {-rol} to "&7Waves: 12, 25*, 38... | Siege Beast"
		set {-cst} to "&7Base Dmg: &c&l-2 HP! &8| &7Bounty: &6+8g bonus"
		set {-sts} to "&7Health: &4x1.85!! &8| &7Speed: &7Siege (-0.8)"
		set {-da} to "&cTankiest regular mob &fin the game,%nl%&fleaks deal &c2 base HP!"
		set {-db} to "&dArcane 5B (Knockback)&f, &6Mortar 5B%nl%&f(stun) & &aPlague Reactor 5B"
	else if idx is 13:
		set {-ico} to "td:textures/gui/mob_voidwalker.png"
		set {-tit} to "&5&lVoidwalker"
		set {-rol} to "&7Waves: 13, 26, 39... | Void Elite"
		set {-cst} to "&7Base Dmg: &c-1 HP &8| &7Bounty: &6+9g bonus"
		set {-sts} to "&7HP: &cx1.35 &8| &dDodge 15%% + Regen 1.5%%/tick"
		set {-da} to "&dCombines high speed, regen%nl%&dand evasion &fall at once!"
		set {-db} to "&bTesla 5B &f(strips regen) +%nl%&bBeacon 5B &f(100%% tower accuracy)"
	else if idx is 14:
		set {-ico} to "td:textures/gui/mob_boss.png"
		set {-tit} to "&c&l☠ BOSS: Archfiend"
		set {-rol} to "&7Every 5 waves (5, 10...) | Hell Boss"
		set {-cst} to "&7Base Dmg: &4&l-5 HP! &8| &7Bounty: &6165..390g"
		set {-sts} to "&7Huge HP &8| &cImmune to Freeze / Knockback"
		set {-da} to "&cBreaching deals 5 base HP!%nl%&fHeals 5%% HP through Chrono-Nexus portals"
		set {-db} to "&dArcane Spire 5A &f(x2.2 Bosses + 5%% HP)%nl%&fset to &cMax HP [T] &fpriority!"
	else if idx is 15:
		set {-ico} to "td:textures/gui/mob_iceboss.png"
		set {-tit} to "&b&l☠ BOSS: Frost Emperor"
		set {-rol} to "&7Waves 15, 25... | Ice Titan"
		set {-cst} to "&7Base Dmg: &4&l-5 HP! &8| &7Bounty: &6315..600g+"
		set {-sts} to "&7Boss HP: &bx1.15 &8| &7Heavy Armor"
		set {-da} to "&bReinforced late-campaign Boss%nl%&fwith a colossal HP pool"
		set {-db} to "&bCryo-Obelisk 5B &f(+30%% dmg vs boss!)%nl%&f+ &cRailgun 5B (Gauss Caliber)"
	else if idx is 16:
		set {-ico} to "td:textures/gui/mob_megaboss.png"
		set {-tit} to "&4&l☠ MEGA-BOSS: Void Overlord"
		set {-rol} to "&7Campaign Finale & Endless Mode ∞"
		set {-cst} to "&7Base Dmg: &4&l-5 HP! &8| &7Bounty: &6Mega-Jackpot"
		set {-sts} to "&7Boss HP: &4x1.40!! &8| &7Lord of the End"
		set {-da} to "&4The ultimate test of your defense.%nl%&fScales endlessly in ∞ mode!"
		set {-db} to "&6Banner 5A + Radar 5B combo&f,%nl%&dArcane 5A &f& &bCryo 5B (+30%% dmg)!"

	set image of screen element "wk_ico" for p to {-ico}
	set text of screen element "wk_title" for p to {-tit}
	set text of screen element "wk_role" for p to {-rol}
	set text of screen element "wk_cost" for p to {-cst}
	set text of screen element "wk_stats" for p to {-sts}
	set text of screen element "wk_ha" for p to "&c&l⚠ TRAITS & THREAT"
	set text of screen element "wk_da" for p to {-da}
	set text of screen element "wk_hb" for p to "&a&l💡 HOW TO COUNTER (STRATEGY)"
	set text of screen element "wk_db" for p to {-db}

# ==========================================================
#  GAME LAUNCH (1..4 PLAYERS, 6 MAPS, ENDLESS MODE)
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
	TdLog({-g}, "&d&l∞ ENDLESS MODE!")
	set {-nextw} to {-td-wave::%{-g}%} + 1
	TdSyncStatus({-g}, "&d&l∞ Endless Mode activated! &7Press &aStart/Space &7for wave %{-nextw}%!")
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
	set {-td-log::%host%::1} to "&7Waiting for Wave 1..."
	set {-td-log::%host%::2} to "&b[T] &7— target priority"
	set {-td-log::%host%::3} to "&64★→5★ &7— branches A & B!"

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
	TdLog(host, "&a▶ Match started!")
	if {-td-endless::%host%} is 1:
		TdLog(host, "&d∞ Mode: Endless!")
	if {-m} is 6:
		TdLog(host, "&b🌀 Portals A & B active!")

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
		# Map 6: Chrono-Nexus — 3 isolated islands, 2 teleporter pairs & CENTRAL BASE!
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
		# Invisible backdrop — clicking empty space clears active tool and closes 5★ popup
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Top HUD (wave, gold, HP, score + NEXT WAVE RADAR + mode/co-op)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eCurrent Wave"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Personal Gold"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cBase Health"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aTeam Score"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Next Wave Radar"
		text "&7Next: &aSlimes" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aValley &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Tactical frame + HD map 352x176 (texture 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA38BDF8 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_valley.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ BOSS: %value%/%max%" shadow layer 14 hidden

		# Right panel — Event Log (scrollbar-free list)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Tactical tower range radar circles
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Build grid 16x8 (22x22 per tile)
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

		# Tower level stars & 5A/5B specialization pool (up to 32 towers)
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

		# 11 regular enemy slots + 1 Boss slot + slim HP bars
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

		# 6 flying HD projectiles
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# ✦5★ specialization selection modal (Path A or Path B) at tower Lv.4!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ CHOOSE 5★ EVOLUTION (570g) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Path A" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Description A" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Branch A (570g)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Path B" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Description B" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Branch B (570g)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Cancel" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Status bar + Victory/Defeat overlay + Endless Mode button!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&e[1] Ballista &7— LMB to build/upgrade | &b[T] Tower Target &7| &64★→5★ Path A/B!" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lBASE FALLEN!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fPress &eR &f(restart) or &eM &f(menu)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ ENDLESS MODE [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dContinue this same match into waves 1..∞%nl%&7with all your towers to climb the Leaderboard!"

		# Bottom bar: 9 HD towers + Target Priority [T], Sell [X], Auto, Cursor, Restart, Menu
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
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Elven Ballista &650g%nl%&8▪ &7Dmg: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78%nl%&6✦ 5A Barrage: &f2 targets at once%nl%&b✦ 5B Piercer: &fpierces shield/dodge + dmg vs fast"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Vulcan Mortar &695g%nl%&8▪ &7Dmg: &f36 &c(Splash) &8| &7Range: &b74%nl%&6✦ 5A Napalm: &fmega-splash + strong burn%nl%&b✦ 5B Cluster: &fx1.45 dmg + concussion (stun)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Cryo-Obelisk &685g%nl%&8▪ &7Aura: &f8 dmg &b(40% slow in 76 radius)%nl%&6✦ 5A Deep Freeze: &f55% slow + 18% freeze%nl%&b✦ 5B Brittle Ice: &ffoes take +30% dmg from all towers!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Arcane Spire &6130g%nl%&8▪ &7Dmg: &f32 &8| &7Range: &b106%nl%&6✦ 5A Annihilator: &fx2.2 vs Bosses + 5% max HP%nl%&b✦ 5B Singularity: &fsplash + knocks mobs back!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Plasma Tesla &6115g%nl%&8▪ &7Dmg: &f20 &b(Chains 3 foes) &8| &7Range: &b86%nl%&6✦ 5A Chain Storm: &f6 targets + micro-stun%nl%&b✦ 5B Superconductor: &fx1.8 dmg + strips shield & regen!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Falcon Railgun &6150g%nl%&8▪ &7Dmg: &f56 &c(25% Crit) &8| &7Range: &b172%nl%&6✦ 5A Executioner: &f45% crit x2.5 + Execute <22% HP%nl%&b✦ 5B Gauss Caliber: &f+35 range, x2.05 armor-piercing"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Plague Reactor &6105g%nl%&8▪ &7Dmg: &f12 + &aAcid (DOT) &8| &7Range: &b80%nl%&6✦ 5A Pandemic: &fpoisons all nearby enemies%nl%&b✦ 5B Bio-Blast: &fx1.5 acid + corpse explosion on death!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Royal Mint &6140g%nl%&8▪ &7Income: &6+28/+50/+80/+120g &7per wave%nl%&6✦ 5A Golden Palace: &f+185g & +1 base HP%nl%&b✦ 5B Central Bank: &f+130g + 12% interest (up to +290g!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] War Beacon (Buffer) &6125g%nl%&8▪ &7Buff Aura: &d+18..42% dmg &7to towers in 68 radius%nl%&6✦ 5A Imperial Banner: &f+55% dmg, fire rate & +25g%nl%&b✦ 5B Targeting Radar: &f+38% dmg, +22% range, true-strike!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aStart/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aStart wave / Speed x1↔x2 &8[Space]"
		toggle "Auto" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aAuto-start waves"
		toggle "Cursor" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bSelected tower icon follows cursor &8[C]"
		button "&bAim" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bTarget Priority Mode &8[T]%nl%&7First → Max HP → Weakest → Fastest%nl%&8(Direct LMB also works on 5★ towers!)"
		button "&cSell" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cSell tower for 70% refund &8[X]"
		button "Reset" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eRestart map &8[R]"
		button "Menu" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eMap Select, Leaderboard & Encyclopedia &8[M]"

		# Cursor-attached icon of the active tool
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap2(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Invisible backdrop — clicking empty space clears active tool and closes 5★ popup
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Top HUD (wave, gold, HP, score + NEXT WAVE RADAR + mode/co-op)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eCurrent Wave"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Personal Gold"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cBase Health"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aTeam Score"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Next Wave Radar"
		text "&7Next: &aSlimes" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aValley &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Tactical frame + HD map 352x176 (texture 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AAF97316 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_volcano.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ BOSS: %value%/%max%" shadow layer 14 hidden

		# Right panel — Event Log (scrollbar-free list)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Tactical tower range radar circles
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Build grid 16x8 (22x22 per tile)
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

		# Tower level stars & 5A/5B specialization pool (up to 32 towers)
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

		# 11 regular enemy slots + 1 Boss slot + slim HP bars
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

		# 6 flying HD projectiles
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# ✦5★ specialization selection modal (Path A or Path B) at tower Lv.4!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ CHOOSE 5★ EVOLUTION (570g) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Path A" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Description A" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Branch A (570g)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Path B" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Description B" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Branch B (570g)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Cancel" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Status bar + Victory/Defeat overlay + Endless Mode button!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&6Lava Canyon: &f+10% tower dmg | &b[T] Target Priority &7| &64★→5★ Paths A/B" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lBASE FALLEN!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fPress &eR &f(restart) or &eM &f(menu)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ ENDLESS MODE [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dContinue this same match into waves 1..∞%nl%&7with all your towers to climb the Leaderboard!"

		# Bottom bar: 9 HD towers + Target Priority [T], Sell [X], Auto, Cursor, Restart, Menu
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
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Elven Ballista &650g%nl%&8▪ &7Dmg: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78%nl%&6✦ 5A Barrage: &f2 targets at once%nl%&b✦ 5B Piercer: &fpierces shield/dodge + dmg vs fast"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Vulcan Mortar &695g%nl%&8▪ &7Dmg: &f36 &c(Splash) &8| &7Range: &b74%nl%&6✦ 5A Napalm: &fmega-splash + strong burn%nl%&b✦ 5B Cluster: &fx1.45 dmg + concussion (stun)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Cryo-Obelisk &685g%nl%&8▪ &7Aura: &f8 dmg &b(40% slow in 76 radius)%nl%&6✦ 5A Deep Freeze: &f55% slow + 18% freeze%nl%&b✦ 5B Brittle Ice: &ffoes take +30% dmg from all towers!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Arcane Spire &6130g%nl%&8▪ &7Dmg: &f32 &8| &7Range: &b106%nl%&6✦ 5A Annihilator: &fx2.2 vs Bosses + 5% max HP%nl%&b✦ 5B Singularity: &fsplash + knocks mobs back!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Plasma Tesla &6115g%nl%&8▪ &7Dmg: &f20 &b(Chains 3 foes) &8| &7Range: &b86%nl%&6✦ 5A Chain Storm: &f6 targets + micro-stun%nl%&b✦ 5B Superconductor: &fx1.8 dmg + strips shield & regen!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Falcon Railgun &6150g%nl%&8▪ &7Dmg: &f56 &c(25% Crit) &8| &7Range: &b172%nl%&6✦ 5A Executioner: &f45% crit x2.5 + Execute <22% HP%nl%&b✦ 5B Gauss Caliber: &f+35 range, x2.05 armor-piercing"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Plague Reactor &6105g%nl%&8▪ &7Dmg: &f12 + &aAcid (DOT) &8| &7Range: &b80%nl%&6✦ 5A Pandemic: &fpoisons all nearby enemies%nl%&b✦ 5B Bio-Blast: &fx1.5 acid + corpse explosion on death!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Royal Mint &6140g%nl%&8▪ &7Income: &6+28/+50/+80/+120g &7per wave%nl%&6✦ 5A Golden Palace: &f+185g & +1 base HP%nl%&b✦ 5B Central Bank: &f+130g + 12% interest (up to +290g!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] War Beacon (Buffer) &6125g%nl%&8▪ &7Buff Aura: &d+18..42% dmg &7to towers in 68 radius%nl%&6✦ 5A Imperial Banner: &f+55% dmg, fire rate & +25g%nl%&b✦ 5B Targeting Radar: &f+38% dmg, +22% range, true-strike!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aStart/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aStart wave / Speed x1↔x2 &8[Space]"
		toggle "Auto" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aAuto-start waves"
		toggle "Cursor" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bSelected tower icon follows cursor &8[C]"
		button "&bAim" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bTarget Priority Mode &8[T]%nl%&7First → Max HP → Weakest → Fastest%nl%&8(Direct LMB also works on 5★ towers!)"
		button "&cSell" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cSell tower for 70% refund &8[X]"
		button "Reset" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eRestart map &8[R]"
		button "Menu" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eMap Select, Leaderboard & Encyclopedia &8[M]"

		# Cursor-attached icon of the active tool
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap3(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Invisible backdrop — clicking empty space clears active tool and closes 5★ popup
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Top HUD (wave, gold, HP, score + NEXT WAVE RADAR + mode/co-op)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eCurrent Wave"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Personal Gold"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cBase Health"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aTeam Score"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Next Wave Radar"
		text "&7Next: &aSlimes" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aValley &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Tactical frame + HD map 352x176 (texture 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA38BDF8 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_ice.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ BOSS: %value%/%max%" shadow layer 14 hidden

		# Right panel — Event Log (scrollbar-free list)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Tactical tower range radar circles
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Build grid 16x8 (22x22 per tile)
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

		# Tower level stars & 5A/5B specialization pool (up to 32 towers)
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

		# 11 regular enemy slots + 1 Boss slot + slim HP bars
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

		# 6 flying HD projectiles
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# ✦5★ specialization selection modal (Path A or Path B) at tower Lv.4!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ CHOOSE 5★ EVOLUTION (570g) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Path A" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Description A" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Branch A (570g)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Path B" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Description B" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Branch B (570g)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Cancel" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Status bar + Victory/Defeat overlay + Endless Mode button!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&bIce Citadel: &f+12% range | &b[T] Target Priority &7| &64★→5★ Paths A/B" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lBASE FALLEN!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fPress &eR &f(restart) or &eM &f(menu)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ ENDLESS MODE [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dContinue this same match into waves 1..∞%nl%&7with all your towers to climb the Leaderboard!"

		# Bottom bar: 9 HD towers + Target Priority [T], Sell [X], Auto, Cursor, Restart, Menu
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
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Elven Ballista &650g%nl%&8▪ &7Dmg: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78%nl%&6✦ 5A Barrage: &f2 targets at once%nl%&b✦ 5B Piercer: &fpierces shield/dodge + dmg vs fast"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Vulcan Mortar &695g%nl%&8▪ &7Dmg: &f36 &c(Splash) &8| &7Range: &b74%nl%&6✦ 5A Napalm: &fmega-splash + strong burn%nl%&b✦ 5B Cluster: &fx1.45 dmg + concussion (stun)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Cryo-Obelisk &685g%nl%&8▪ &7Aura: &f8 dmg &b(40% slow in 76 radius)%nl%&6✦ 5A Deep Freeze: &f55% slow + 18% freeze%nl%&b✦ 5B Brittle Ice: &ffoes take +30% dmg from all towers!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Arcane Spire &6130g%nl%&8▪ &7Dmg: &f32 &8| &7Range: &b106%nl%&6✦ 5A Annihilator: &fx2.2 vs Bosses + 5% max HP%nl%&b✦ 5B Singularity: &fsplash + knocks mobs back!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Plasma Tesla &6115g%nl%&8▪ &7Dmg: &f20 &b(Chains 3 foes) &8| &7Range: &b86%nl%&6✦ 5A Chain Storm: &f6 targets + micro-stun%nl%&b✦ 5B Superconductor: &fx1.8 dmg + strips shield & regen!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Falcon Railgun &6150g%nl%&8▪ &7Dmg: &f56 &c(25% Crit) &8| &7Range: &b172%nl%&6✦ 5A Executioner: &f45% crit x2.5 + Execute <22% HP%nl%&b✦ 5B Gauss Caliber: &f+35 range, x2.05 armor-piercing"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Plague Reactor &6105g%nl%&8▪ &7Dmg: &f12 + &aAcid (DOT) &8| &7Range: &b80%nl%&6✦ 5A Pandemic: &fpoisons all nearby enemies%nl%&b✦ 5B Bio-Blast: &fx1.5 acid + corpse explosion on death!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Royal Mint &6140g%nl%&8▪ &7Income: &6+28/+50/+80/+120g &7per wave%nl%&6✦ 5A Golden Palace: &f+185g & +1 base HP%nl%&b✦ 5B Central Bank: &f+130g + 12% interest (up to +290g!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] War Beacon (Buffer) &6125g%nl%&8▪ &7Buff Aura: &d+18..42% dmg &7to towers in 68 radius%nl%&6✦ 5A Imperial Banner: &f+55% dmg, fire rate & +25g%nl%&b✦ 5B Targeting Radar: &f+38% dmg, +22% range, true-strike!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aStart/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aStart wave / Speed x1↔x2 &8[Space]"
		toggle "Auto" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aAuto-start waves"
		toggle "Cursor" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bSelected tower icon follows cursor &8[C]"
		button "&bAim" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bTarget Priority Mode &8[T]%nl%&7First → Max HP → Weakest → Fastest%nl%&8(Direct LMB also works on 5★ towers!)"
		button "&cSell" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cSell tower for 70% refund &8[X]"
		button "Reset" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eRestart map &8[R]"
		button "Menu" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eMap Select, Leaderboard & Encyclopedia &8[M]"

		# Cursor-attached icon of the active tool
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap4(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Invisible backdrop — clicking empty space clears active tool and closes 5★ popup
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Top HUD (wave, gold, HP, score + NEXT WAVE RADAR + mode/co-op)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eCurrent Wave"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Personal Gold"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cBase Health"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aTeam Score"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Next Wave Radar"
		text "&7Next: &aSlimes" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aValley &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Tactical frame + HD map 352x176 (texture 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA22C55E border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_swamp.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ BOSS: %value%/%max%" shadow layer 14 hidden

		# Right panel — Event Log (scrollbar-free list)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Tactical tower range radar circles
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Build grid 16x8 (22x22 per tile)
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

		# Tower level stars & 5A/5B specialization pool (up to 32 towers)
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

		# 11 regular enemy slots + 1 Boss slot + slim HP bars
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

		# 6 flying HD projectiles
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# ✦5★ specialization selection modal (Path A or Path B) at tower Lv.4!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ CHOOSE 5★ EVOLUTION (570g) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Path A" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Description A" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Branch A (570g)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Path B" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Description B" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Branch B (570g)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Cancel" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Status bar + Victory/Defeat overlay + Endless Mode button!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&2Cursed Swamp: &f+20% mob gold | &cCannot build on quagmire tiles!" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lBASE FALLEN!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fPress &eR &f(restart) or &eM &f(menu)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ ENDLESS MODE [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dContinue this same match into waves 1..∞%nl%&7with all your towers to climb the Leaderboard!"

		# Bottom bar: 9 HD towers + Target Priority [T], Sell [X], Auto, Cursor, Restart, Menu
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
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Elven Ballista &650g%nl%&8▪ &7Dmg: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78%nl%&6✦ 5A Barrage: &f2 targets at once%nl%&b✦ 5B Piercer: &fpierces shield/dodge + dmg vs fast"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Vulcan Mortar &695g%nl%&8▪ &7Dmg: &f36 &c(Splash) &8| &7Range: &b74%nl%&6✦ 5A Napalm: &fmega-splash + strong burn%nl%&b✦ 5B Cluster: &fx1.45 dmg + concussion (stun)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Cryo-Obelisk &685g%nl%&8▪ &7Aura: &f8 dmg &b(40% slow in 76 radius)%nl%&6✦ 5A Deep Freeze: &f55% slow + 18% freeze%nl%&b✦ 5B Brittle Ice: &ffoes take +30% dmg from all towers!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Arcane Spire &6130g%nl%&8▪ &7Dmg: &f32 &8| &7Range: &b106%nl%&6✦ 5A Annihilator: &fx2.2 vs Bosses + 5% max HP%nl%&b✦ 5B Singularity: &fsplash + knocks mobs back!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Plasma Tesla &6115g%nl%&8▪ &7Dmg: &f20 &b(Chains 3 foes) &8| &7Range: &b86%nl%&6✦ 5A Chain Storm: &f6 targets + micro-stun%nl%&b✦ 5B Superconductor: &fx1.8 dmg + strips shield & regen!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Falcon Railgun &6150g%nl%&8▪ &7Dmg: &f56 &c(25% Crit) &8| &7Range: &b172%nl%&6✦ 5A Executioner: &f45% crit x2.5 + Execute <22% HP%nl%&b✦ 5B Gauss Caliber: &f+35 range, x2.05 armor-piercing"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Plague Reactor &6105g%nl%&8▪ &7Dmg: &f12 + &aAcid (DOT) &8| &7Range: &b80%nl%&6✦ 5A Pandemic: &fpoisons all nearby enemies%nl%&b✦ 5B Bio-Blast: &fx1.5 acid + corpse explosion on death!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Royal Mint &6140g%nl%&8▪ &7Income: &6+28/+50/+80/+120g &7per wave%nl%&6✦ 5A Golden Palace: &f+185g & +1 base HP%nl%&b✦ 5B Central Bank: &f+130g + 12% interest (up to +290g!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] War Beacon (Buffer) &6125g%nl%&8▪ &7Buff Aura: &d+18..42% dmg &7to towers in 68 radius%nl%&6✦ 5A Imperial Banner: &f+55% dmg, fire rate & +25g%nl%&b✦ 5B Targeting Radar: &f+38% dmg, +22% range, true-strike!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aStart/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aStart wave / Speed x1↔x2 &8[Space]"
		toggle "Auto" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aAuto-start waves"
		toggle "Cursor" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bSelected tower icon follows cursor &8[C]"
		button "&bAim" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bTarget Priority Mode &8[T]%nl%&7First → Max HP → Weakest → Fastest%nl%&8(Direct LMB also works on 5★ towers!)"
		button "&cSell" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cSell tower for 70% refund &8[X]"
		button "Reset" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eRestart map &8[R]"
		button "Menu" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eMap Select, Leaderboard & Encyclopedia &8[M]"

		# Cursor-attached icon of the active tool
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap5(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Invisible backdrop — clicking empty space clears active tool and closes 5★ popup
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Top HUD (wave, gold, HP, score + NEXT WAVE RADAR + mode/co-op)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eCurrent Wave"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Personal Gold"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cBase Health"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aTeam Score"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Next Wave Radar"
		text "&7Next: &aSlimes" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aValley &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Tactical frame + HD map 352x176 (texture 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AAA855F7 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_void.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ BOSS: %value%/%max%" shadow layer 14 hidden

		# Right panel — Event Log (scrollbar-free list)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Tactical tower range radar circles
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Build grid 16x8 (22x22 per tile)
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

		# Tower level stars & 5A/5B specialization pool (up to 32 towers)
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

		# 11 regular enemy slots + 1 Boss slot + slim HP bars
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

		# 6 flying HD projectiles
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# ✦5★ specialization selection modal (Path A or Path B) at tower Lv.4!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ CHOOSE 5★ EVOLUTION (570g) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Path A" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Description A" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Branch A (570g)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Path B" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Description B" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Branch B (570g)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Cancel" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Status bar + Victory/Defeat overlay + Endless Mode button!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&dSky Rift [HARDCORE]: &fx1.5 leaderboard score | &cCannot build on chasms!" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lBASE FALLEN!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fPress &eR &f(restart) or &eM &f(menu)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ ENDLESS MODE [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dContinue this same match into waves 1..∞%nl%&7with all your towers to climb the Leaderboard!"

		# Bottom bar: 9 HD towers + Target Priority [T], Sell [X], Auto, Cursor, Restart, Menu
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
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Elven Ballista &650g%nl%&8▪ &7Dmg: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78%nl%&6✦ 5A Barrage: &f2 targets at once%nl%&b✦ 5B Piercer: &fpierces shield/dodge + dmg vs fast"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Vulcan Mortar &695g%nl%&8▪ &7Dmg: &f36 &c(Splash) &8| &7Range: &b74%nl%&6✦ 5A Napalm: &fmega-splash + strong burn%nl%&b✦ 5B Cluster: &fx1.45 dmg + concussion (stun)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Cryo-Obelisk &685g%nl%&8▪ &7Aura: &f8 dmg &b(40% slow in 76 radius)%nl%&6✦ 5A Deep Freeze: &f55% slow + 18% freeze%nl%&b✦ 5B Brittle Ice: &ffoes take +30% dmg from all towers!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Arcane Spire &6130g%nl%&8▪ &7Dmg: &f32 &8| &7Range: &b106%nl%&6✦ 5A Annihilator: &fx2.2 vs Bosses + 5% max HP%nl%&b✦ 5B Singularity: &fsplash + knocks mobs back!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Plasma Tesla &6115g%nl%&8▪ &7Dmg: &f20 &b(Chains 3 foes) &8| &7Range: &b86%nl%&6✦ 5A Chain Storm: &f6 targets + micro-stun%nl%&b✦ 5B Superconductor: &fx1.8 dmg + strips shield & regen!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Falcon Railgun &6150g%nl%&8▪ &7Dmg: &f56 &c(25% Crit) &8| &7Range: &b172%nl%&6✦ 5A Executioner: &f45% crit x2.5 + Execute <22% HP%nl%&b✦ 5B Gauss Caliber: &f+35 range, x2.05 armor-piercing"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Plague Reactor &6105g%nl%&8▪ &7Dmg: &f12 + &aAcid (DOT) &8| &7Range: &b80%nl%&6✦ 5A Pandemic: &fpoisons all nearby enemies%nl%&b✦ 5B Bio-Blast: &fx1.5 acid + corpse explosion on death!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Royal Mint &6140g%nl%&8▪ &7Income: &6+28/+50/+80/+120g &7per wave%nl%&6✦ 5A Golden Palace: &f+185g & +1 base HP%nl%&b✦ 5B Central Bank: &f+130g + 12% interest (up to +290g!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] War Beacon (Buffer) &6125g%nl%&8▪ &7Buff Aura: &d+18..42% dmg &7to towers in 68 radius%nl%&6✦ 5A Imperial Banner: &f+55% dmg, fire rate & +25g%nl%&b✦ 5B Targeting Radar: &f+38% dmg, +22% range, true-strike!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aStart/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aStart wave / Speed x1↔x2 &8[Space]"
		toggle "Auto" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aAuto-start waves"
		toggle "Cursor" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bSelected tower icon follows cursor &8[C]"
		button "&bAim" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bTarget Priority Mode &8[T]%nl%&7First → Max HP → Weakest → Fastest%nl%&8(Direct LMB also works on 5★ towers!)"
		button "&cSell" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cSell tower for 70% refund &8[X]"
		button "Reset" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eRestart map &8[R]"
		button "Menu" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eMap Select, Leaderboard & Encyclopedia &8[M]"

		# Cursor-attached icon of the active tool
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

function TdOpenMap6(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set:
		set {-g} to %p%
	open screen "Tower Defense" to p:
		# Invisible backdrop — clicking empty space clears active tool and closes 5★ popup
		box at 0 0 size 2000x2000 anchor center color #00000000 layer -1 run TdClearTool(player) keep open
		# Top HUD (wave, gold, HP, score + NEXT WAVE RADAR + mode/co-op)
		box at 0 -114 size 468x22 anchor center color #E6090E1A gradient #E6111C33 border #FF38BDF8 border_width 1 radius 6 shadow blur layer 11
		box at -206 -114 size 48x15 anchor center color #CC162032 border #4438BDF8 radius 4 layer 11
		box at -153 -114 size 52x15 anchor center color #CC162032 border #44FACC15 radius 4 layer 11
		box at -103 -114 size 42x15 anchor center color #CC162032 border #44EF4444 radius 4 layer 11
		box at -51 -114 size 56x15 anchor center color #CC162032 border #4422C55E radius 4 layer 11
		box at 44 -114 size 128x15 anchor center color #CC162032 border #55F59E0B radius 4 layer 11
		box at 171 -114 size 120x15 anchor center color #CC162032 border #44C084FC radius 4 layer 11
		image "td:textures/gui/icon_wave.png" at -222 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&eCurrent Wave"
		text "&f0/20" at -199 -114 anchor center shadow scale 0.85 layer 12 id hud_wave
		image "td:textures/gui/icon_coin.png" at -171 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&6Personal Gold"
		text "&6120" at -146 -114 anchor center shadow scale 0.85 layer 12 id hud_gold
		image "td:textures/gui/icon_heart.png" at -116 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&cBase Health"
		text "&c10" at -96 -114 anchor center shadow scale 0.85 layer 12 id hud_hp
		image "td:textures/gui/icon_trophy.png" at -71 -114 size 10x10 texture 32x32 anchor center layer 12 tooltip "&aTeam Score"
		text "&a0" at -44 -114 anchor center shadow scale 0.85 layer 12 id hud_score
		image "td:textures/gui/mob_slime.png" at -11 -114 size 12x12 texture 64x64 anchor center layer 12 id hud_nico tooltip "&e📡 Next Wave Radar"
		text "&7Next: &aSlimes" at 50 -114 anchor center shadow scale 0.76 layer 12 id hud_ntxt
		text "&aValley &7[x1]" at 171 -114 anchor center shadow scale 0.8 layer 12 id hud_team

		# Tactical frame + HD map 352x176 (texture 896x448)
		box at -56 -8 size 358x182 anchor center color #AA090E1A border #AA06B6D4 border_width 2 radius 5 shadow layer 0
		image "td:textures/gui/map_nexus.png" at -56 -8 size 352x176 texture 896x448 anchor center layer 1 id map run TdClearTool(player) keep open
		bar "boss_bar" value 100 max 100 at -56 -88 size 210x8 anchor center color #FFEF4444 background #CC1A0A0A text "&c&l☠ BOSS: %value%/%max%" shadow layer 14 hidden

		# Interactive Teleporter indicators & tooltips (Portal A — Cyan, Portal B — Amber)
		box at -199 3 size 22x22 anchor center color #00000000 layer 4 id tp_a_in run TdClearTool(player) keep open tooltip "&b&l🌀 Portal A [ENTRY]%nl%&8▪ &7Instantly warps mobs to the%nl%&7  Eastern Island &b(▶A bottom right)%nl%&b⚡ Phase Warp: &fclears slow & heals 5% max HP"
		text "&b&lA▶" at -199 10 anchor center shadow scale 0.6 layer 5
		box at 87 47 size 22x22 anchor center color #00000000 layer 4 id tp_a_out run TdClearTool(player) keep open tooltip "&b&l🌀 Portal A [EXIT]%nl%&8▪ &7Enemies emerge here from &bPortal A▶%nl%&8▪ &7Route continues up & left toward &6Portal B▶"
		text "&b&l▶A" at 87 54 anchor center shadow scale 0.6 layer 5
		box at -1 -19 size 22x22 anchor center color #00000000 layer 4 id tp_b_in run TdClearTool(player) keep open tooltip "&6&l🌀 Portal B [ENTRY]%nl%&8▪ &7Instantly warps mobs to the%nl%&7  Central Sanctum &6(▶B top left)%nl%&6⚡ Phase Warp: &fclears slow & heals 5% max HP"
		text "&6&lB▶" at -1 -12 anchor center shadow scale 0.6 layer 5
		box at -177 -63 size 22x22 anchor center color #00000000 layer 4 id tp_b_out run TdClearTool(player) keep open tooltip "&6&l🌀 Portal B [EXIT]%nl%&8▪ &7Final sector! From here mobs cross%nl%&7  the bridge straight down to the Central Base!"
		text "&6&l▶B" at -177 -56 anchor center shadow scale 0.6 layer 5

		# Right panel — Event Log (scrollbar-free list)
		box at 179 -8 size 110x182 anchor center color #E6090E1A gradient #E6111827 border #6638BDF8 border_width 1 radius 5 shadow blur layer 11
		list from {-td-log::%{-g}%::*} vertical no scrollbar header "&b&l⚡ EVENTS" at 179 -8 size 104x174 anchor center layer 12 id ev_log:
			row "%loop-value%"

		# Tactical tower range radar circles
		image "td:textures/gui/range_circle.png" at 0 0 size 154x154 texture 256x256 anchor center layer 2 id rng_s hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 208x208 texture 256x256 anchor center layer 2 id rng_m hidden
		image "td:textures/gui/range_circle.png" at 0 0 size 310x310 texture 256x256 anchor center layer 2 id rng_l hidden
		image "td:textures/gui/range_buff.png" at 0 0 size 150x150 texture 256x256 anchor center layer 2 id rng_b hidden

		# Build grid 16x8 (22x22 per tile)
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

		# Tower level stars & 5A/5B specialization pool (up to 32 towers)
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

		# 11 regular enemy slots + 1 Boss slot + slim HP bars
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

		# 6 flying HD projectiles
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr1 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr2 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr3 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr4 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr5 hidden
		image "td:textures/gui/proj_arrow.png" at 0 0 size 10x10 texture 20x20 anchor center layer 9 id pr6 hidden

		# ✦5★ specialization selection modal (Path A or Path B) at tower Lv.4!
		box at -56 -8 size 286x128 anchor center color #F4080D1A gradient #F4111C34 border #FFFACC15 border_width 2 radius 7 shadow blur layer 21 id evo_bg hidden
		text "&6&l✦ CHOOSE 5★ EVOLUTION (570g) ✦" at -56 -59 anchor center shadow scale 0.9 layer 22 id evo_hdr hidden
		box at -124 -6 size 126x76 anchor center color #EE101B30 border #CCEAB308 radius 5 layer 21 id evo_box_a hidden
		box at 12 -6 size 126x76 anchor center color #EE101B30 border #CC38BDF8 radius 5 layer 21 id evo_box_b hidden
		text "&6✦ Path A" at -124 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_a hidden
		text "&7Description A" at -124 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_a hidden
		button "&6✦ Branch A (570g)" at -124 19 size 112x15 anchor center layer 23 id evo_btn_a run TdConfirmEvo(player, 1) keep open hidden
		text "&b✦ Path B" at 12 -35 anchor center shadow scale 0.82 layer 22 id evo_tit_b hidden
		text "&7Description B" at 12 -12 anchor center shadow scale 0.68 layer 22 id evo_dsc_b hidden
		button "&b✦ Branch B (570g)" at 12 19 size 112x15 anchor center layer 23 id evo_btn_b run TdConfirmEvo(player, 2) keep open hidden
		button "&7✖ Cancel" at -56 44 size 82x14 anchor center layer 23 id evo_close run TdCloseEvo(player) keep open hidden

		# Status bar + Victory/Defeat overlay + Endless Mode button!
		box at 0 92 size 468x13 anchor center color #E60B1220 border #3338BDF8 radius 3 layer 11
		text "&b🌀 Chrono-Nexus: &7hover portals &bA &7& &6B &7for route | &b[T] Tower Target" at 0 92 anchor center shadow scale 0.88 layer 12 id status_txt
		text "&c&lBASE FALLEN!" at -56 -22 anchor center shadow scale 1.4 layer 20 id end_title hidden
		text "&fPress &eR &f(restart) or &eM &f(menu)" at -56 -2 anchor center shadow layer 20 id end_sub hidden
		button "&d&l∞ ENDLESS MODE [E]" at -56 20 size 174x18 anchor center layer 21 id end_endless_btn run TdContinueEndless(player) keep open hidden tooltip "&dContinue this same match into waves 1..∞%nl%&7with all your towers to climb the Leaderboard!"

		# Bottom bar: 9 HD towers + Target Priority [T], Sell [X], Auto, Cursor, Restart, Menu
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
		image "td:textures/gui/tower_archer.png" at -218 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico1 run TdSelectTool(player, 1) keep open tooltip "&e&l[1] Elven Ballista &650g%nl%&8▪ &7Dmg: &f15 &8| &7CD: &a0.4s &8| &7Range: &b78%nl%&6✦ 5A Barrage: &f2 targets at once%nl%&b✦ 5B Piercer: &fpierces shield/dodge + dmg vs fast"
		text "&e[1]50" at -218 131 anchor center shadow scale 0.85 layer 12 id lbl1
		image "td:textures/gui/tower_cannon.png" at -186 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico2 run TdSelectTool(player, 2) keep open tooltip "&6&l[2] Vulcan Mortar &695g%nl%&8▪ &7Dmg: &f36 &c(Splash) &8| &7Range: &b74%nl%&6✦ 5A Napalm: &fmega-splash + strong burn%nl%&b✦ 5B Cluster: &fx1.45 dmg + concussion (stun)"
		text "&7[2]95" at -186 131 anchor center shadow scale 0.85 layer 12 id lbl2
		image "td:textures/gui/tower_frost.png" at -154 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico3 run TdSelectTool(player, 3) keep open tooltip "&b&l[3] Cryo-Obelisk &685g%nl%&8▪ &7Aura: &f8 dmg &b(40% slow in 76 radius)%nl%&6✦ 5A Deep Freeze: &f55% slow + 18% freeze%nl%&b✦ 5B Brittle Ice: &ffoes take +30% dmg from all towers!"
		text "&7[3]85" at -154 131 anchor center shadow scale 0.85 layer 12 id lbl3
		image "td:textures/gui/tower_mage.png" at -122 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico4 run TdSelectTool(player, 4) keep open tooltip "&d&l[4] Arcane Spire &6130g%nl%&8▪ &7Dmg: &f32 &8| &7Range: &b106%nl%&6✦ 5A Annihilator: &fx2.2 vs Bosses + 5% max HP%nl%&b✦ 5B Singularity: &fsplash + knocks mobs back!"
		text "&7[4]130" at -122 131 anchor center shadow scale 0.85 layer 12 id lbl4
		image "td:textures/gui/tower_tesla.png" at -90 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico5 run TdSelectTool(player, 5) keep open tooltip "&b&l[5] Plasma Tesla &6115g%nl%&8▪ &7Dmg: &f20 &b(Chains 3 foes) &8| &7Range: &b86%nl%&6✦ 5A Chain Storm: &f6 targets + micro-stun%nl%&b✦ 5B Superconductor: &fx1.8 dmg + strips shield & regen!"
		text "&7[5]115" at -90 131 anchor center shadow scale 0.85 layer 12 id lbl5
		image "td:textures/gui/tower_sniper.png" at -58 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico6 run TdSelectTool(player, 6) keep open tooltip "&c&l[6] Falcon Railgun &6150g%nl%&8▪ &7Dmg: &f56 &c(25% Crit) &8| &7Range: &b172%nl%&6✦ 5A Executioner: &f45% crit x2.5 + Execute <22% HP%nl%&b✦ 5B Gauss Caliber: &f+35 range, x2.05 armor-piercing"
		text "&7[6]150" at -58 131 anchor center shadow scale 0.85 layer 12 id lbl6
		image "td:textures/gui/tower_poison.png" at -26 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico7 run TdSelectTool(player, 7) keep open tooltip "&a&l[7] Plague Reactor &6105g%nl%&8▪ &7Dmg: &f12 + &aAcid (DOT) &8| &7Range: &b80%nl%&6✦ 5A Pandemic: &fpoisons all nearby enemies%nl%&b✦ 5B Bio-Blast: &fx1.5 acid + corpse explosion on death!"
		text "&7[7]105" at -26 131 anchor center shadow scale 0.85 layer 12 id lbl7
		image "td:textures/gui/tower_farm.png" at 6 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico8 run TdSelectTool(player, 8) keep open tooltip "&6&l[8] Royal Mint &6140g%nl%&8▪ &7Income: &6+28/+50/+80/+120g &7per wave%nl%&6✦ 5A Golden Palace: &f+185g & +1 base HP%nl%&b✦ 5B Central Bank: &f+130g + 12% interest (up to +290g!)"
		text "&7[8]140" at 6 131 anchor center shadow scale 0.85 layer 12 id lbl8
		image "td:textures/gui/tower_buffer.png" at 38 115 size 19x19 texture 64x64 anchor center hover_scale 1.15 layer 12 id ico9 run TdSelectTool(player, 9) keep open tooltip "&d&l[9] War Beacon (Buffer) &6125g%nl%&8▪ &7Buff Aura: &d+18..42% dmg &7to towers in 68 radius%nl%&6✦ 5A Imperial Banner: &f+55% dmg, fire rate & +25g%nl%&b✦ 5B Targeting Radar: &f+38% dmg, +22% range, true-strike!"
		text "&7[9]125" at 38 131 anchor center shadow scale 0.85 layer 12 id lbl9
		button "&aStart/x2" at 86 112 size 54x15 anchor center run TdWaveOrSpeed(player) keep open tooltip "&aStart wave / Speed x1↔x2 &8[Space]"
		toggle "Auto" id autowave at 141 112 size 50x15 anchor center value false color #22C55E tooltip "&aAuto-start waves"
		toggle "Cursor" id cursortog at 198 112 size 62x15 anchor center value true color #38BDF8 tooltip "&bSelected tower icon follows cursor &8[C]"
		button "&bAim" at 78 129 size 38x15 anchor center id btn_prio run TdTogglePrioMode(player) keep open tooltip "&bTarget Priority Mode &8[T]%nl%&7First → Max HP → Weakest → Fastest%nl%&8(Direct LMB also works on 5★ towers!)"
		button "&cSell" at 121 129 size 44x15 anchor center run TdToggleSell(player) keep open tooltip "&cSell tower for 70% refund &8[X]"
		button "Reset" at 166 129 size 42x15 anchor center run TdRestartCurrent(player) keep open tooltip "&eRestart map &8[R]"
		button "Menu" at 210 129 size 40x15 anchor center run TdOpenMenu(player) keep open tooltip "&eMap Select, Leaderboard & Encyclopedia &8[M]"

		# Cursor-attached icon of the active tool
		image "td:textures/gui/tower_archer.png" at 0 0 size 15x15 texture 64x64 anchor center follow cursor layer 24 id cursor_icon hidden

# ==========================================================
#  CONTROLS, TARGET PRIORITIES [T] & 5A / 5B EVOLUTION FORK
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
	set text of screen element "evo_hdr" for p to "&6&l✦ CHOOSE 5★ SPECIALIZATION (570g) ✦"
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
		set text of screen element "status_txt" for p to "&eThis tower was already upgraded or sold!"
		stop
	if {-td-gold::%p%} < 570:
		set text of screen element "status_txt" for p to "&cNeed &6570g &cfor ✦5★ evolution!"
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
	set text of screen element "btn_prio" for p to "&bAim"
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
	set text of screen element "btn_prio" for p to "&bAim"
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
		set text of screen element "status_txt" for p to "&e[1] Ballista (50g) &8| &65A: &fBarrage (2 targets) &8| &b5B: &fShield Piercer"
	else if tool is 2:
		set {-ctex} to "td:textures/gui/tower_cannon.png"
		set text of screen element "lbl2" for p to "&6[2]95"
		set text of screen element "status_txt" for p to "&6[2] Mortar (95g) &8| &65A: &fNapalm (burn) &8| &b5B: &fCluster (stun)"
	else if tool is 3:
		set {-ctex} to "td:textures/gui/tower_frost.png"
		set text of screen element "lbl3" for p to "&b[3]85"
		set text of screen element "status_txt" for p to "&b[3] Cryo-Obelisk (85g) &8| &65A: &fDeep Freeze &8| &b5B: &fBrittle Ice (+30%% dmg)"
	else if tool is 4:
		set {-ctex} to "td:textures/gui/tower_mage.png"
		set text of screen element "lbl4" for p to "&d[4]130"
		set text of screen element "status_txt" for p to "&d[4] Arcane Spire (130g) &8| &65A: &fBoss Slayer &8| &b5B: &fSingularity (knockback)"
	else if tool is 5:
		set {-ctex} to "td:textures/gui/tower_tesla.png"
		set text of screen element "lbl5" for p to "&b[5]115"
		set text of screen element "status_txt" for p to "&b[5] Plasma Tesla (115g) &8| &65A: &fStorm (6 targets) &8| &b5B: &fStrips shield & regen"
	else if tool is 6:
		set {-ctex} to "td:textures/gui/tower_sniper.png"
		set text of screen element "lbl6" for p to "&c[6]150"
		set text of screen element "status_txt" for p to "&c[6] Railgun (150g) &8| &65A: &fExecutioner (<22%% HP) &8| &b5B: &fGauss (+35 rng)"
	else if tool is 7:
		set {-ctex} to "td:textures/gui/tower_poison.png"
		set text of screen element "lbl7" for p to "&a[7]105"
		set text of screen element "status_txt" for p to "&a[7] Plague Reactor (105g) &8| &65A: &fPandemic &8| &b5B: &fBio-Blast (corpse)"
	else if tool is 8:
		set {-ctex} to "td:textures/gui/tower_farm.png"
		set text of screen element "lbl8" for p to "&6[8]140"
		set text of screen element "status_txt" for p to "&6[8] Royal Mint (140g) &8| &65A: &f+185g & +1 HP &8| &b5B: &f+130g + 12%% interest"
	else if tool is 9:
		set {-ctex} to "td:textures/gui/tower_buffer.png"
		set text of screen element "lbl9" for p to "&d[9]125"
		set text of screen element "status_txt" for p to "&d[9] War Beacon (125g) &8| &65A: &f+55%% dmg, speed &8| &b5B: &f+38%% dmg, rng, true-hit"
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
		set text of screen element "status_txt" for p to "&7Target priority mode disabled"
	else:
		set {-td-prio-m::%p%} to 1
		set {-td-sell::%p%} to 0
		set {-td-tool::%p%} to 0
		hide screen element "sel_bar" from p
		TdShowRange(p, 0, 0, 0, 0)
		set text of screen element "btn_prio" for p to "&e&lAim*"
		set image of screen element "cursor_icon" for p to "td:textures/gui/proj_sniper.png"
		if {-td-cur-on::%p%} is not 0:
			show screen element "cursor_icon" to p
		set text of screen element "status_txt" for p to "&b&l🎯 TARGET PRIORITY MODE &7— click towers to cycle: &aFirst &7→ &cMax HP &7→ &eWeakest &7→ &bFastest &8[T]"
		play sound ui.button.click to p with volume 0.4 pitch 1.5

function TdCycleTowerPrio(g: player, p: player, tid: number):
	set {-tt} to {-td-tt::%g%::%tid%}
	if {-tt} is 3 or {-tt} >= 8:
		set text of screen element "status_txt" for p to "&7Aura/economy towers don't use single-target priority!"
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
	set text of screen element "status_txt" for p to "&b🎯 Tower priority set to: %{-pname}% &8(First / Max HP / Weakest / Fastest)"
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
		set text of screen element "btn_prio" for p to "&bAim"
		hide screen element "sel_bar" from p
		TdShowRange(p, 0, 0, 0, 0)
		set image of screen element "cursor_icon" for p to "td:textures/gui/icon_sell.png"
		if {-td-cur-on::%p%} is not 0:
			show screen element "cursor_icon" to p
		set text of screen element "status_txt" for p to "&c&lSELL MODE &7— click your tower to refund 70%% gold (X — cancel)"
		play sound ui.button.click to p with volume 0.4 pitch 0.9

function TdWaveOrSpeed(p: player):
	set {-g} to {-td-host::%p%}
	if {-g} is not set or {-td-active::%{-g}%} is not 1 or {-td-over::%{-g}%} is 1:
		stop
	if {-td-in-wave::%{-g}%} is 1:
		if {-td-speed::%{-g}%} is 1:
			set {-td-speed::%{-g}%} to 2
			TdLog({-g}, "&b⏩ Speed: x2")
		else:
			set {-td-speed::%{-g}%} to 1
			TdLog({-g}, "&7▶ Speed: x1")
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
		set text of screen element "status_txt" for p to "&cHazardous tile (quagmire / rift) — cannot build here!"
		play sound entity.villager.no to p with volume 0.4 pitch 0.9
		stop
	set {-tid} to {-td-grid::%{-g}%::%col%_%row%}
	if {-tid} is not set:
		set {-tid} to 0

	# Target priority mode [T]
	if {-td-prio-m::%p%} is 1:
		if {-tid} is 0:
			set text of screen element "status_txt" for p to "&7Click a built combat tower to change its target priority (T — exit)"
			stop
		TdCycleTowerPrio({-g}, p, {-tid})
		stop

	# Sell [X]
	if {-td-sell::%p%} is 1:
		if {-tid} is 0:
			set text of screen element "status_txt" for p to "&7Tile is empty"
			stop
		set {-own} to {-td-towner::%{-g}%::%{-tid}%}
		if {-own} is not %p% and %p% is not {-g}:
			set text of screen element "status_txt" for p to "&cThat tower belongs to &f%{-own}%&c!"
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
		gui float "&6+%{-ref}%g" at {-tx} {-ty} color "#FACC15" for 16 ticks to {-td-online::%{-g}%::*}
		gui particle "gold" count 8 at {-tx} {-ty} spread 22 to {-td-online::%{-g}%::*}
		TdLog({-g}, "&c✖ %p% &7(+%{-ref}%g)")
		TdSyncSound({-g}, "entity.experience_orb.pickup", 0.6, 0.9)
		TdSyncGoldScore({-g})
		stop

	# Clicking a built tower -> upgrade (Lv.1..3), 5★ branch selector (Lv.4), or cycle target (Lv.5)!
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
				set text of screen element "status_txt" for p to "&6&l✦5★ MAX &8| &7Owner: &f%{-own}% &8| &7Radius: &b%{-td-tmp-rng}%"
			stop

		# At Lv.4, open the interactive ✦5A / ✦5B specialization modal!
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
			set text of screen element "status_txt" for p to "&cNeed &6%{-up}%g &cto upgrade to Lv.%{-nl}%!"
			play sound entity.villager.no to p with volume 0.5 pitch 1.0
			stop
		remove {-up} from {-td-gold::%p%}
		add {-up} to {-td-tcost::%{-g}%::%{-tid}%}
		add 1 to {-td-tl::%{-g}%::%{-tid}%}
		set {-nl} to {-td-tl::%{-g}%::%{-tid}%}
		TdRecalcBuffs({-g})
		gui particle "magic" count 10 at {-tx} {-ty} color "#38BDF8" spread 24 to {-td-online::%{-g}%::*}
		TdLog({-g}, "&b⬆ %p% &f→ Lv.%{-nl}%")
		TdSyncSound({-g}, "entity.player.levelup", 0.5, 1.45)
		if {-nl} is 4:
			set text of screen element "status_txt" for p to "&6★ Level 4 reached! &eClick again to choose ✦5A or ✦5B!"
		TdSyncGoldScore({-g})
		stop

	# Build a new tower (up to 32 on the map)
	set {-tool} to {-td-tool::%p%}
	if {-tool} is not set or {-tool} <= 0:
		TdClearTool(p)
		set text of screen element "status_txt" for p to "&7Select a tower &e1..9 &7below or press &b[T] &7to set target priorities!"
		stop
	set {-slot} to 0
	loop 32 times:
		set {-k} to %loop-number%
		if {-td-ta::%{-g}%::%{-k}%} is 0 and {-slot} is 0:
			set {-slot} to {-k}
	if {-slot} is 0:
		set text of screen element "status_txt" for p to "&c32-tower limit reached! Upgrade existing towers to ✦5★"
		stop

	set {-cost} to 50
	set {-sn} to "Ballista"
	if {-tool} is 2:
		set {-cost} to 95
		set {-sn} to "Mortar"
	else if {-tool} is 3:
		set {-cost} to 85
		set {-sn} to "Obelisk"
	else if {-tool} is 4:
		set {-cost} to 130
		set {-sn} to "Arcane"
	else if {-tool} is 5:
		set {-cost} to 115
		set {-sn} to "Tesla"
	else if {-tool} is 6:
		set {-cost} to 150
		set {-sn} to "Railgun"
	else if {-tool} is 7:
		set {-cost} to 105
		set {-sn} to "Reactor"
	else if {-tool} is 8:
		set {-cost} to 140
		set {-sn} to "Mint"
	else if {-tool} is 9:
		set {-cost} to 125
		set {-sn} to "Beacon"

	if {-td-gold::%p%} < {-cost}:
		TdShowRange(p, 0, 0, 0, 0)
		set text of screen element "status_txt" for p to "&cNot enough gold! Need &6%{-cost}%g"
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
#  WAVES, SPAWNING & ENDLESS MODE (ENDLESS ∞)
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
			TdLog(g, "&4☠ BOSS: Void Overlord!")
			TdSyncSound(g, "entity.wither.spawn", 0.55, 0.85)
		else if {-bk3} is 0:
			TdLog(g, "&4☠ BOSS: Void Overlord!")
			TdSyncSound(g, "entity.wither.spawn", 0.55, 0.85)
		else if {-bkind} >= 3 and {-bk2} is 1:
			TdLog(g, "&b☠ BOSS: Frost Emperor!")
			TdSyncSound(g, "entity.ender_dragon.growl", 0.55, 0.9)
		else:
			TdLog(g, "&c☠ BOSS: Archfiend!")
			TdSyncSound(g, "entity.ender_dragon.growl", 0.5, 1.1)
	else:
		if {-td-endless::%g%} is 1:
			TdLog(g, "&d⚔ Wave %{-w}%/∞")
		else:
			TdLog(g, "&e⚔ Wave %{-w}%/%{-mw}%")
		TdSyncSound(g, "entity.experience_orb.pickup", 0.5, 1.25)
	TdSyncHud(g)

# ==========================================================
#  MAIN GAME TICK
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

	# 1. Enemy spawning
	if {-td-to-spawn::%g%} > 0 or {-td-spawn-boss::%g%} > 0:
		remove 1 from {-td-spawn-cd::%g%}
		if {-td-spawn-cd::%g%} <= 0:
			TdSpawnNext(g)

	# 2. Enemies: regen, brittle ice, burn, poison, movement & teleporters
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

	# 3. Projectile flight
	if {-td-prcnt::%g%} > 0:
		TdMoveProjectiles(g, {-anim})

	# 4. Tower firing (except Royal Mint #8 and War Beacon #9)
	set {-tmax} to {-td-tmax::%g%}
	if {-tmax} > 0:
		loop {-tmax} times:
			set {-ti} to %loop-number%
			if {-td-ta::%g%::%{-ti}%} is 1 and {-td-tt::%g%::%{-ti}%} < 8:
				if {-td-tcd::%g%::%{-ti}%} > 0:
					remove 1 from {-td-tcd::%g%::%{-ti}%}
				else:
					TdTowerTick(g, {-ti})

	# 5. Wave completion + income from Mints (5A Palace / 5B Central Bank) & 5A Beacons + Radar!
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
					gui float "&6+%{-bank-tot}%g Treasury!" at -56 -30 color "#FACC15" for 24 ticks to {-td-online::%g%::*}
					TdLog(g, "&6💰 Treasury: +%{-bank-tot}%g")
				TdLog(g, "&a✔ Wave %{-td-wave::%g%}% (+%{-bonus}%g)")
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
	# Extra threat scaling in Endless Mode past wave 25!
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

	# Boss Spawn (slot 12)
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
		# Instant mob teleport through portal (no mid-air gliding!)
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
				gui float "&b&l⚡ WARP!" at {-x} {-y} color {-pcol} for 16 ticks to {-td-online::%g%::*}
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
			TdLog(g, "&c💔 Breach: -%{-dmg}% HP!")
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
#  SMART TOWERS, TARGET PRIORITIES & 18 SPECIALIZATIONS ✦5A / ✦5B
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

	# Cryo-Obelisk (#3): 5A Deep Freeze (55% slow + 18% freeze) / 5B Brittle Ice (+30% dmg from all towers!)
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

	# Target selection by tower priority: 1=First, 2=Max HP, 3=Weakest, 4=Fastest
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

	# Ballista 5A (Barrage): second projectile at second target!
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
		# Mortar: 5A Napalm (mega-splash + burn) / 5B Cluster (x1.45 dmg + concussion stun)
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
		# Arcane Spire: 5A Boss Annihilator (x2.2 + 5% HP) / 5B Singularity (splash + knockback!)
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
			# Knock regular mob back toward the previous waypoint of its current segment (40% chance)!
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
		# Tesla: 5A Chain Storm (6 targets + stun) / 5B Superconductor (x1.8 dmg + strips shield & regen!)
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
				gui float "&b⚡ SHIELD BROKEN!" at hx hy color "#38BDF8" for 12 ticks to {-td-online::%g%::*}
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
		# Railgun: 5A Executioner (45% crit + Execute <22% HP) / 5B Gauss Caliber (armor pierce + +30% vs Bosses)
		set {-fdmg} to dmg
		set {-pierce} to 0
		if evo is 1:
			chance of 45%:
				set {-fdmg} to round(dmg * 2.5)
				gui float "&c&l-%{-fdmg}% CRIT!" at hx hy color "#FF4444" for 14 ticks to {-td-online::%g%::*}
				gui particle "spark" count 10 at hx hy color "#EF4444" spread 24 to {-td-online::%g%::*}
			if {-td-eboss::%g%::%tgt%} is 0 and {-td-ehp::%g%::%tgt%} <= {-td-emhp::%g%::%tgt%} * 0.22:
				set {-fdmg} to 999999
				gui float "&4&l☠ EXECUTE!" at hx hy color "#EF4444" for 16 ticks to {-td-online::%g%::*}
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
		# Plague Reactor: 5A Pandemic (plague cloud) / 5B Bio-Blast (x1.5 acid + corpse explosion on death!)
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
		# Ballista: standard / 5A Barrage / 5B Piercer (ignores shield & dodge + 35% vs fast enemies!)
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
			gui float "&dDODGE!" at {-td-ex::%g%::%i%} {-td-ey::%g%::%i%} color "#C084FC" for 10 ticks to {-td-online::%g%::*}
			stop
	set {-realDmg} to dmg
	# Brittle Ice mark from Cryo-Obelisk 5B (+30% incoming damage!)
	if {-td-ebrittle::%g%::%i%} > 0 and {-realDmg} < 50000:
		set {-realDmg} to round({-realDmg} * 1.3)
	# Aegis Templar energy shield (-35% damage unless attack pierces shields)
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
		gui float "&6+%{-share}%g" at {-kx} {-ky} color "#FACC15" for 14 ticks to {-td-online::%g%::*}
		gui particle "gold" count 6 at {-kx} {-ky} spread 16 to {-td-online::%g%::*}
		if {-td-eboss::%g%::%i%} is 1:
			set {-td-boss-vis::%g%} to 0
			TdSyncHide(g, "boss_bar")
			gui particle "gold" count 24 at {-kx} {-ky} spread 44 to {-td-online::%g%::*}
			TdLog(g, "&6🏆 Boss defeated!")
			TdSyncSound(g, "ui.toast.challenge_complete", 0.7, 1.1)
		TdSyncGoldScore(g)
		# Corpse Bio-Blast from Plague Reactor 5B!
		if {-was-pop} is 1:
			set {-pop-dmg} to round({-dead-mhp} * 0.12) + 25
			gui particle "poison" count 14 at {-kx} {-ky} spread 32 to {-td-online::%g%::*}
			gui float "&a☣ BIO-BLAST!" at {-kx} {-ky} color "#4ADE80" for 12 ticks to {-td-online::%g%::*}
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
#  VICTORY, DEFEAT, ENDLESS CONTINUATION & RECORDS
# ==========================================================

function TdLose(g: player):
	set {-td-over::%g%} to 1
	set {-td-in-wave::%g%} to 0
	TdClearProjectiles(g)
	if {-td-endless::%g%} is 1:
		TdSyncTxt(g, "end_title", "&d&lENDLESS RUN OVER! (Wave %{-td-wave::%g%}%)")
	else:
		TdSyncTxt(g, "end_title", "&c&lBASE FALLEN! (Wave %{-td-wave::%g%}%/%{-td-maxw::%g%}%)")
	TdSyncTxt(g, "end_sub", "&fScore: &e%{-td-score::%g%}% &7— press &eR &7(restart) or &eM &7(menu)")
	TdSyncHide(g, "end_endless_btn")
	TdSyncShow(g, "end_title")
	TdSyncShow(g, "end_sub")
	TdLog(g, "&c✖ Ended on W.%{-td-wave::%g%}%")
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
	TdSyncTxt(g, "end_title", "&6&lVICTORY! ALL %{-td-maxw::%g%}% WAVES CLEARED!")
	TdSyncTxt(g, "end_sub", "&aScore: &e%{-td-score::%g%}% &8| &eR &7— restart &8| &eM &7— menu &8| &dE — ∞ mode!")
	TdSyncShow(g, "end_title")
	TdSyncShow(g, "end_sub")
	TdSyncShow(g, "end_endless_btn")
	fade screen of {-td-online::%g%::*} to #FFD700 in 3 stay 4 out 14 ticks
	gui particle "gold" count 32 at -56 -10 spread 80 to {-td-online::%g%::*}
	TdLog(g, "&6🏆 VICTORY! %{-td-score::%g%}% pts")
	TdSyncSound(g, "ui.toast.challenge_complete", 0.9, 1.0)
	TdSaveScore(g)

function TdSaveScore(g: player):
	set {-sc} to {-td-score::%g%}
	set {-m} to {-td-map::%g%}
	set {-mstr} to "&aValley"
	if {-m} is 2:
		set {-mstr} to "&6Canyon"
	else if {-m} is 3:
		set {-mstr} to "&bCitadel"
	else if {-m} is 4:
		set {-mstr} to "&2Swamp"
	else if {-m} is 5:
		set {-mstr} to "&dRift"
	else if {-m} is 6:
		set {-mstr} to "&3Nexus"
	set {-wstr} to "W.%{-td-wave::%g%}%"
	if {-td-endless::%g%} is 1:
		set {-wstr} to "&dW.%{-td-wave::%g%}% ∞"
	set {-meta} to "%{-mstr}% &7%{-wstr}%"
	loop {-td-team::%g%::*}:
		set {-tp} to %loop-value%
		if {td::lb::%{-tp}%} is not set:
			set {td::lb::%{-tp}%} to {-sc}
			set {td::lb_meta::%{-tp}%} to {-meta}
		else if {-sc} >= {td::lb::%{-tp}%}:
			set {td::lb::%{-tp}%} to {-sc}
			set {td::lb_meta::%{-tp}%} to {-meta}
