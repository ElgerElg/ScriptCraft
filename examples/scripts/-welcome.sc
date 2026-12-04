# ==========================================================
#  welcome.sc — join events, effects, variables, and commands with arguments
#  Copied disabled (-welcome.sc). To enable: /sc enable welcome
#  Reload: /sc reload welcome. Disable: /sc disable welcome
#  Indentation uses Tab. One Tab equals four spaces; spaces are also accepted.
# ==========================================================

on join:
	add 1 to {joins::%player%}
	if {joins::%player%} is 1:
		send "&aHello, &e%player%&a! Welcome for the first time." to player
		set {coins::%player%} to 20
		send "&7Starting &e20 coins&7. Shop: &f/menu" to player
	else:
		send "&aWelcome back, &e%player%&a! Join #%{joins::%player%}%." to player
	set {-online_since::%player%} to "today"
	broadcast "&7%player% joined (online: %online%)"

on quit:
	broadcast "&7%player% left"

# Trailing part of the line without a parameter list goes into %args%.
command /bc:
	permission: 2
	aliases: broadcast
	if "%args%" is "":
		send "&cUsage: /bc <announcement text>" to player
		stop
	broadcast "&6[Announcement] &f%args%"

# permission, aliases, and executable by are written BELOW the command, not in the header.
command /kit:
	permission: 2
	aliases: starter
	give player diamond 3
	give player bread 16
	heal player
	feed player
	send "&6Starter kit given." to player

command /buff:
	permission: 2
	aliases: boost
	heal player
	feed player
	extinguish player
	give player effect speed for 60 seconds level 2
	give player effect night_vision for 120 seconds
	play sound entity.player.levelup to player
	send title "&6Buff" with subtitle "&eSpeed and Night Vision" to player
	send action bar "&aHealth and hunger restored" to player

# Toggle flight for yourself or a specified player.
command /fly [player]:
	permission: 2
	if arg-1 is not set:
		if player is flying:
			set flying of player to false
			send action bar "&7Flight disabled" to player
		else:
			set flying of player to true
			send action bar "&bFlight enabled" to player
	else:
		if arg-1 is flying:
			set flying of arg-1 to false
			send action bar "&7Flight disabled" to arg-1
			reply "&7Flight disabled for &f%arg-1%"
		else:
			set flying of arg-1 to true
			send action bar "&bFlight enabled" to arg-1
			reply "&bFlight enabled for &f%arg-1%"

# Change game mode: /gm <0|1|2|3> [player] (or s/c/a/sp).
function SetPlayerGm(target: player, mode: text):
	if mode is "0" or "s" or "survival":
		set gamemode of target to survival
		send action bar "&aSurvival mode" to target
	else if mode is "1" or "c" or "creative":
		set gamemode of target to creative
		send action bar "&bCreative mode" to target
	else if mode is "2" or "a" or "adventure":
		set gamemode of target to adventure
		send action bar "&eAdventure mode" to target
	else if mode is "3" or "sp" or "spectator":
		set gamemode of target to spectator
		send action bar "&7Spectator mode" to target

command /gm <text> [player]:
	permission: 2
	aliases: gamemode
	if arg-1 is not "0" and arg-1 is not "1" and arg-1 is not "2" and arg-1 is not "3" and arg-1 is not "s" and arg-1 is not "c" and arg-1 is not "a" and arg-1 is not "sp" and arg-1 is not "survival" and arg-1 is not "creative" and arg-1 is not "adventure" and arg-1 is not "spectator":
		send "&cUsage: /gm <0|1|2|3> [player]" to player
		stop
	if arg-2 is not set:
		SetPlayerGm(player, arg-1)
	else:
		SetPlayerGm(arg-2, arg-1)
		reply "&aGame mode for &f%arg-2% &achanged."

# Both arguments are optional: /heal, /heal Steve, /heal Steve 10.
command /heal [player] [integer]:
	permission: 2
	aliases: h
	executable by: players and console
	if arg-1 is not set:
		heal player
		feed player
		send action bar "&aHealth restored" to player
	else if arg-2 is not set:
		heal arg-1
		send action bar "&aYou were healed by %player%" to arg-1
		reply "&aHealed %arg-1%"
	else:
		heal arg-1 by arg-2
		send action bar "&a%player% is healing you (+%arg-2%)" to arg-1
		reply "&aHealed %arg-1% by %arg-2%"

# Spawn point and personal home are stored as a full location (world + coordinates + rotation).
command /setspawn:
	permission: 2
	set {spawn} to location of player
	send "&aSpawn point saved." to player

command /spawn:
	aliases: hub
	if {spawn} is not set:
		send "&cSpawn point is not set yet (/setspawn)." to player
	else:
		teleport player to {spawn}
		send action bar "&aTeleporting to spawn" to player

command /sethome:
	aliases: sh
	set {home::%player%} to location of player
	send "&aHome saved!" to player

command /home:
	aliases: base
	if {home::%player%} is not set:
		send "&cSet your home first: /sethome" to player
	else:
		teleport player to {home::%player%}
		send "&aYou are home." to player

command /look:
	if targeted player is set:
		send "&eYou are looking at &6%targeted%" to player
		send action bar "&c%player% is looking at you" to targeted player
	else:
		send "&7There is nobody in front of you" to player

command /gather:
	permission: 2
	teleport other players in radius 80 of player to player
	loop all players:
		send "&e%loop-player%, gather at %player%" to loop-player
	play sound entity.player.levelup to @a

command /nearbuff:
	permission: 2
	give @a[distance=..10] effect regeneration for 10 seconds
	send title "&aRegeneration" to @a[distance=..10]

command /coins:
	aliases: bal, balance
	if {coins::%player%} is not set:
		set {coins::%player%} to 0
	send "&eCoins: &6%{coins::%player%}%" to player

# chance of — random branch. {-worked} lasts until server restart.
command /work:
	aliases: job
	if {-worked::%player%} is set:
		send "&cYou already worked. Rest until server restart." to player
	else:
		add 5 to {coins::%player%}
		set {-worked::%player%} to true
		chance of 25%:
			add 5 to {coins::%player%}
			send "&dBonus! +5 more." to player
		send "&a+5 coins. Balance: &6%{coins::%player%}%" to player

command /pay <player> <integer>:
	aliases: transfer
	if {coins::%player%} < arg-2:
		send "&cNot enough coins. Balance: %{coins::%player%}%" to player
	else if arg-2 < 1:
		send "&cAmount must be greater than zero." to player
	else:
		remove arg-2 from {coins::%player%}
		add arg-2 to {coins::%arg-1%}
		send "&aTransferred &6%arg-2% &acoins to &f%arg-1%" to player
		send "&a%player% transferred &6%arg-2% &acoins to you" to arg-1
