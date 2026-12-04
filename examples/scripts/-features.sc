# ==========================================================
#  features.sc — first join, chat interception, delayed dice roll, and timer
#  Copied disabled (-features.sc). To enable: /sc enable features
# ==========================================================

on first join:
	give player bread 16
	send "&aWelcome, %player%!" to player

on chat:
	if %message% is "hp":
		cancel event
		set {hp} to health of player
		set {max} to max health of player
		send "&cHealth: %{hp}% / %{max}%" to player

command /roll:
	set {roll} to random integer between 1 and 6
	if {roll} is 6:
		send "&aRolled a 6!" to player
		give 2 levels to player
	else if {roll} >= 4:
		send "&eRolled %{roll}%" to player
	else:
		send "&7Rolled %{roll}%" to player
	wait 1 second
	send "&7Roll recorded" to player

every 10 seconds:
	loop all players:
		if health of loop-player < 6 and loop-player is not in creative:
			heal loop-player by 2
