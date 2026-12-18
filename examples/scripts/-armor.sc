define attribute armor:
	target: players
	type: shield
	min: 0
	max: 20
	default: 20
	regen: 2
	delay: 5

on join or load:
	create hud "armor_demo" for player:
		bar "armor_points" value 20 max 20 at 8 -44 size 120x12 anchor bottom_left color #2DD4BF background #CC102537 text "&f%value%/%max%" shadow smooth trail
		bar "armor_health" value health of player max max health of player at 8 -28 size 120x12 anchor bottom_left color #EF4444 background #CC371B28 text "&f%value%/%max%" shadow smooth trail

every 4 ticks:
	loop all players:
		set value of hud bar "armor_points" for loop-player to attribute "armor" of loop-player
