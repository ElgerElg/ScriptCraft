# ScriptCraft 1.4.9 • infobar
# 4 тика = 0,2 с. Расход 10/с, восстановление 5/с.
define attribute stamina:
	target: players
	min: 0
	max: 100
	default: 100
	regen: 0
	delay: 0

define attribute armor:
	target: players
	min: 0
	max: 1000000
	default: 0
	regen: 0
	delay: 0

on join or load or respawn:
	set attribute_max "armor" of player to 100
	create hud "infobar" for player enter_anim fade:
		box at 6 -6 size 222x106 anchor bottom_left color #E2172333 gradient #DC0A111D border #48557692 border_width 1 radius 9 shadow blur layer 1 id background design nanovg
		box at 16 -77 size 3x25 anchor bottom_left color #7CF3D0 gradient #45A7FF radius 1 layer 2 id accent design nanovg
		text "%{RPName::%player%}% %{RPSurname::%player%}%" at 25 -89 size 191x16 anchor bottom_left color #F2F7FF shadow layer 3 id rp_n_sr design nanovg font "unionmc_scprp/fonts/web_bold.ttf" align left valign middle font_size 15
		text "%prefix of player%" at 25 -76 size 114x12 anchor bottom_left color #A3B7CE layer 3 id prefix design nanovg font "unionmc_scprp/fonts/web_bold.ttf" align left valign middle font_size 11
		box at 16 -71 size 202x1 anchor bottom_left color #385D7590 layer 2 id divider design nanovg

		image "unionmc_scprp:textures/gui/hp_icon_5.png" at 16 -51 size 14x14 texture 16x16 anchor bottom_left color #FF8092 layer 3 id hp_icon idle_anim heartbeat anim_amp 0.08
		bar "hpbar" value health max max_health bar_style pill at 35 -51 size 131x14 anchor bottom_left color #F04F70 color2 #FF896D background #FF432639 text "%value% / %max%" shadow smooth trail pulse_low layer 3 design nanovg font "unionmc_scprp/fonts/web_bold.ttf" align center valign middle font_size 11
		image "unionmc_scprp:textures/gui/armor_icon_5.png" at 16 -33 size 14x14 texture 16x16 anchor bottom_left color #8CC4FF layer 3 id armor_icon
		bar "armorbar" value attribute "armor" of player max attribute_max "armor" of player bar_style pill at 35 -33 size 131x14 anchor bottom_left color #3978EE color2 #63C7FF background #FF1D3553 text "%value% / %max%" shadow smooth trail layer 3 design nanovg font "unionmc_scprp/fonts/web_bold.ttf" align center valign middle font_size 11
		bar "foodbar" value food max 20 direction ring bar_style ring thickness 3 at 180 -33 size 32x32 anchor bottom_left color #FFB34D color2 #FFE695 background #FF493728 smooth pulse_low layer 3 design nanovg
		image "unionmc_scprp:textures/gui/food_icon_5.png" at 189 -42 size 14x14 texture 16x16 anchor bottom_left color #FFD78C layer 4 id food_icon

		image "unionmc_scprp:textures/gui/sprint_icon_5.png" at 16 -14 size 14x14 texture 16x16 anchor bottom_left color #6DEBD1 layer 3 id stamina_icon
		bar "staminabar" value attribute "stamina" of player max attribute_max "stamina" of player bar_style segmented segments 10 at 35 -18 size 177x6 anchor bottom_left color #22C9B8 color2 #86F4BA background #FF244049 smooth pulse_low layer 3 design nanovg
		text "ПЕРЕДЫШКА" at 143 -76 size 73x12 anchor bottom_left color #FFBE73 shadow layer 4 id exhausted hidden design nanovg font "unionmc_scprp/fonts/web_bold.ttf" align right valign middle font_size 10

on damage of player:
	set {_pool} to attribute "armor" of player
	if {_pool} > 0:
		set {_hit} to %damage%
		if {_hit} <= {_pool}:
			set attribute "armor" of player to {_pool} - {_hit}
			cancel event
		else:
			set attribute "armor" of player to 0
			set damage to {_hit} - {_pool}

# При <= 6 единицах еды клиент сам прекращает спринт даже с зажатой клавишей.
# Храним разницу, а не копию всей шкалы, чтобы учитывать еду во время паузы.
function InfobarCapFood(p: player):
	if p is in gamemode survival or p is in gamemode adventure:
		set {_food} to food level of p
		if {_food} > 6:
			set {_extra} to {_food} - 6
			if {-infobar.food::%p%} is set:
				add {-infobar.food::%p%} to {_extra}
			if {_extra} > 14:
				set {_extra} to 14
			set {-infobar.food::%p%} to {_extra}
			set food level of p to 6
			# HUD из таймера вычисляется в контексте получателя, без локальных переменных функции.
			set value of hud bar "foodbar" for p to {-infobar.food::%player%} + 6

function InfobarRelease(p: player):
	if {-infobar.food::%p%} is set:
		set {_food} to food level of p
		add {-infobar.food::%p%} to {_food}
		set food level of p to {_food}
		set value of hud bar "foodbar" for p to "food"
		delete {-infobar.food::%p%}
	delete {-infobar.lock::%p%}
	hide hud element "exhausted" for p

on sprint:
	if %sprinting% is "true":
		if {-infobar.lock::%player%} is set or attribute "stamina" of player <= 0:
			cancel event

on consume:
	if {-infobar.lock::%player%} is set:
		InfobarCapFood(player)

# Таймер истощения обрабатывается раньше проверки бега.
# Удержание и повторное нажатие спринта не сбрасывают 25 шагов паузы.
every 4 ticks:
	loop all players:
		set {_s} to attribute "stamina" of loop-player
		if {-infobar.lock::%loop-player%} is set:
			remove 1 from {-infobar.lock::%loop-player%}
			if {-infobar.lock::%loop-player%} <= 0:
				add 1 to attribute "stamina" of loop-player
				set {-infobar.rest::%loop-player%} to 0
				InfobarRelease(loop-player)
			else:
				InfobarCapFood(loop-player)
		else:
			if {_s} > 0:
				if loop-player is sprinting:
					remove 2 from attribute "stamina" of loop-player
					set {_s} to attribute "stamina" of loop-player
					set {-infobar.rest::%loop-player%} to 10
				else:
					if {_s} < attribute_max "stamina" of loop-player:
						if {-infobar.rest::%loop-player%} is not set:
							set {-infobar.rest::%loop-player%} to 10
						if {-infobar.rest::%loop-player%} > 0:
							remove 1 from {-infobar.rest::%loop-player%}
						if {-infobar.rest::%loop-player%} <= 0:
							add 1 to attribute "stamina" of loop-player
					else:
						if {-infobar.rest::%loop-player%} is set:
							delete {-infobar.rest::%loop-player%}
			if {_s} <= 0:
				delete {-infobar.rest::%loop-player%}
				set {-infobar.lock::%loop-player%} to 25
				InfobarCapFood(loop-player)
				show hud element "exhausted" for loop-player

on quit or unload or death:
	if {-infobar.lock::%player%} is set:
		InfobarRelease(player)
	delete {-infobar.rest::%player%}
