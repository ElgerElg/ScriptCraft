define attribute armor:
	target: players
	min: 0
	max: 20
	default: 20
	regen: 2
	delay: 5

on damage of player:
	set {_hit} to %damage%
	set {_pool} to attribute "armor" of player
	if {_hit} <= {_pool}:
		set attribute "armor" of player to {_pool} - {_hit}
		cancel event
	else:
		set attribute "armor" of player to 0
		set damage to {_hit} - {_pool}

on join or load:
	create hud "armor_demo" for player:
		bar "armor_points" value 20 max 20 at 8 -44 size 120x12 anchor bottom_left color #2DD4BF background #CC102537 text "&f%value%/%max%" shadow smooth trail hidden
		bar "armor_health" value health of player max max health of player at 8 -28 size 120x12 anchor bottom_left color #EF4444 background #CC371B28 text "&f%value%/%max%" shadow smooth trail

every 4 ticks:
	loop all players:
		set {_points} to attribute "armor" of loop-player
		if {_points} > 0:
			set value of hud bar "armor_points" for loop-player to {_points}
			show hud element "armor_points" for loop-player
		else:
			hide hud element "armor_points" for loop-player
