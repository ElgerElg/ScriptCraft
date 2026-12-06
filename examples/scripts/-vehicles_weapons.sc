# ==============================================================================
#  vehicles_weapons.sc — Showcase of ScriptCraft v1.2.6 Physics, Raycast,
#                        3D Weapons (1st + 3rd Person), Vehicles & 3D World Screens
#  Enable: /sc enable vehicles_weapons   |   Reload resources: /sc reload resources
#  In-game commands:
#    /garage       — spawns the 3D Cyber Rover car, gives the 3D Pulse Carbine,
#                    and places an interactive 3D World Screen terminal in front of you!
#    /scale_demo   — tests physical scale with separate visual size & custom hitbox
# ==============================================================================

namespace gecko

# ------------------------------------------------------------------------------
#  1. CUSTOM 3D WEAPON WITH 1ST & 3RD PERSON ANIMATIONS + HOT CRAFTING RECIPE
# ------------------------------------------------------------------------------

define item pulse_carbine:
	name: "&b&lPulse Carbine 'Vector-9'"
	lore: "&7LMB — 3D Raycast shot (2.5x Headshot!)\n&7Hold RMB — tactical holographic sight\n&7Press [R] — animated magazine reload\n&81st person: GeckoLib | 3rd person: PlayerAnimator"
	stack: 1
	damage: 6
	model: "gecko:pulse_carbine"
	texture: "gecko:textures/item/pulse_carbine.png"
	animation: "gecko:pulse_carbine"
	idle_animation: "idle"
	scale: 1.0
	# Hold RMB: 1st-person GeckoLib ADS + 3rd-person PlayerAnimator tactical stance
	hold: true
	hold_geo_animation: "aim"
	hold_geo_view: first_person
	hold_player_animation: "gecko:carbine_aim"
	hold_player_view: third_person

define recipe pulse_carbine_craft:
	type: shaped
	result: "gecko:pulse_carbine"
	shape: "IGI", "RDR", " S "
	keys: I = "minecraft:iron_ingot", G = "minecraft:amethyst_shard", R = "minecraft:redstone", D = "minecraft:diamond", S = "minecraft:netherite_scrap"

# ------------------------------------------------------------------------------
#  2. CUSTOM 3D DRIVABLE CAR (AI: VEHICLE + 4 SPINNING WHEELS + LED GLOWMASK)
# ------------------------------------------------------------------------------

define entity cyber_rover:
	name: "&b&lCyber Rover GT"
	ai: vehicle
	model: "gecko:cyber_rover"
	texture: "gecko:textures/entity/cyber_rover.png"
	animation: "gecko:cyber_rover"
	idle_animation: "idle"
	walk_animation: "drive"
	health: 100
	hitbox: 1.9x1.25
	mount_y: 0.38
	scale: 1.0
	glow: true
	particle_bone: "exhaust_locator=smoke"
	spawn_egg: "#0F172A #38BDF8"

# ------------------------------------------------------------------------------
#  3. RAYCAST SHOOTING (LMB) + MAGAZINE RELOAD (KEY R) WITH TRUE LOCAL {_VARS}
# ------------------------------------------------------------------------------

on left click:
	if held item of player is "gecko:pulse_carbine":
		cancel event
		if {carbine_reloading::%player%} is true:
			send actionbar "&c⟳ Reloading magazine..." to player
			stop
		if {carbine_cd::%player%} is true:
			stop
		if {carbine_ammo::%player%} is not set:
			set {carbine_ammo::%player%} to 24
		if {carbine_ammo::%player%} <= 0:
			play sound block.dispenser.fail to player with volume 0.8 pitch 1.5
			send actionbar "&cEmpty magazine! Press &e[R]&c to reload" to player
			stop

		remove 1 from {carbine_ammo::%player%}
		set {carbine_cd::%player%} to true

		# Dual animations: 1st-person GeckoLib recoil + 3rd-person PlayerAnimator shoulder kick!
		play item animation "shoot" on player first_person speed 1.15
		play animation "gecko:carbine_fire" on player in third person speed 1.1
		play sound gecko:plasma_shot at player with volume 0.85 pitch 1.25
		shake camera of player with intensity 0.35 for 3 ticks

		# Universal 3D Raycast piercing glass and tall grass up to 65 blocks
		raycast from eye of player distance 65 pass_through "glass,tall_grass"

		if raycast hit entity:
			# True call-local variables {_dmg} and {_tag} — isolated per shot!
			set {_dmg} to 8
			set {_tag} to "&bHIT"
			if "%ray_bone%" is "head":
				set {_dmg} to 20
				set {_tag} to "&c&lHEADSHOT x2.5!"
				hitmarker for player crit color #FF3366
				play sound entity.arrow.hit_player to player with volume 0.9 pitch 1.6
			else:
				hitmarker for player color #38BDF8
			damage raycast hit entity by {_dmg}
			spawn particle electric_spark at raycast hit location count 14 speed 0.12
			send actionbar "%{_tag}% &7(-%{_dmg}% HP | Zone: &f%ray_bone%&7) &8| &bAmmo: %{carbine_ammo::%player%}%/24" to player
		else if raycast hit block:
			spawn particle electric_spark at raycast hit location count 8 speed 0.06
			send actionbar "&bAmmo: &f%{carbine_ammo::%player%}%/24 &8| &7Impact: %ray_block% (%ray_face%)" to player
		else:
			send actionbar "&bAmmo: &f%{carbine_ammo::%player%}%/24" to player

		wait 4 ticks
		delete {carbine_cd::%player%}

on key r:
	if held item of player is "gecko:pulse_carbine":
		if {carbine_reloading::%player%} is true:
			stop
		set {carbine_reloading::%player%} to true
		play item animation "reload" on player first_person speed 1.0
		play animation "gecko:carbine_reload" on player in third person speed 1.0
		play sound item.armor.equip_iron at player with volume 0.9 pitch 1.3
		send actionbar "&e⟳ Reloading Pulse Carbine..." to player
		wait 24 ticks
		set {carbine_ammo::%player%} to 24
		delete {carbine_reloading::%player%}
		play sound block.iron_trapdoor.close at player with volume 0.7 pitch 1.7
		send actionbar "&a✔ Magazine full: &f24/24" to player

# ------------------------------------------------------------------------------
#  4. VEHICLE MOUNTING, WASD + SPACE NITRO DRIVING & DIGITAL SPEEDOMETER HUD
# ------------------------------------------------------------------------------

on right click:
	if "%clicked_entity%" is "gecko:cyber_rover":
		cancel event
		make player ride clicked entity
		play sound block.beacon.activate at player with volume 0.6 pitch 1.5

on mount "gecko:cyber_rover":
	create hud "rover_dash" for player:
		box at 0 -48 size 190x34 anchor bottom color #CC0F172A border #8838BDF8 radius 8 layer 0
		text "&b⚡ SPEED: &f0 km/h" at 0 -58 anchor bottom align center shadow id "rover_spd" layer 2
		text "&7[W/A/S/D] Drive  •  &e[SPACE] Nitro" at 0 -43 anchor bottom align center scale 0.8 id "rover_hint" layer 2

on dismount "gecko:cyber_rover":
	remove hud "rover_dash" from player
	play geo animation "idle" on vehicle of player loop

on steer "gecko:cyber_rover":
	set {_top_speed} to 0.78
	set {_anim} to "drive"
	if "%jump%" is "true":
		if %forward% > 0.1:
			set {_top_speed} to 1.22
			set {_anim} to "boost"
			spawn particle flame at location of vehicle of player count 4 speed 0.03

	drive vehicle of player speed {_top_speed} turn_speed 4.8 step_height 1.2

	set {_kmh} to round(vehicle speed of player * 3.6)
	if {_kmh} > 2:
		play geo animation {_anim} on vehicle of player loop
	else:
		play geo animation "idle" on vehicle of player loop
	set text of hud "rover_spd" for player to "&b⚡ SPEED: &f%{_kmh}% km/h"

# ------------------------------------------------------------------------------
#  5. SHOWCASE COMMANDS: /garage (CAR + WEAPON + 3D WORLD SCREEN) & /scale_demo
# ------------------------------------------------------------------------------

command /garage:
	give player gecko:pulse_carbine 1
	set {carbine_ammo::%player%} to 24

	# Calculate horizontal forward & right vectors from player's yaw so both car and 3D screen spawn right in front of you!
	set {_rad} to yaw of player * 0.0174533
	set {_fx} to 0 - sin({_rad})
	set {_fz} to cos({_rad})
	set {_car_pos} to location of player ~~ vector({_fx} * 3.0 - {_fz} * 2.4, 0, {_fz} * 3.0 + {_fx} * 2.4)
	spawn geo entity "gecko:cyber_rover" at {_car_pos}

	# Place an interactive 3D NanoVG World Screen right in front of the player at eye level!
	set {_panel_pos} to location of player ~~ vector({_fx} * 3.6, 1.65, {_fz} * 3.6)
	create world screen "garage_terminal" at {_panel_pos} yaw (yaw of player + 180) size 3x2 resolution 360x240 distance 10 double_sided:
		box at 0 0 size 340x220 anchor center color #DD0B1120 border #AA38BDF8 radius 12 layer 0
		text "&b&l⚡ CYBER GARAGE TERMINAL" at 0 16 anchor top align center scale 1.2 shadow layer 2
		text "&7Aim with your crosshair & click directly in 3D!" at 0 36 anchor top align center scale 0.85 id "ws_status" layer 2
		button "&bSpawn Cyber Rover" at -78 -10 size 144x28 anchor center bg #FF0284C7 radius 6 hover_anim lift id "btn_car" layer 2
		button "&eGive Pulse Carbine" at 78 -10 size 144x28 anchor center bg #FFD97706 radius 6 hover_anim lift id "btn_gun" layer 2
		button "&dSpawn Target Dummy" at -78 30 size 144x28 anchor center bg #FF7C3AED radius 6 hover_anim lift id "btn_dummy" layer 2
		toggle "Low Gravity Arena" value false at 78 30 size 144x28 anchor center id "tgl_grav" layer 2
		button "&cClose 3D Terminal" at 0 -14 size 150x24 anchor bottom bg #FF991B1B radius 6 id "btn_close" layer 2

	send "&b[ScriptCraft 1.2.6] &fSpawned &bCyber Rover GT&f, issued &bPulse Carbine&f, and projected a &e3D World Screen&f!" to player

on world screen click "garage_terminal":
	if "%element%" is "btn_car":
		spawn geo entity "gecko:cyber_rover" at location of player ~~ vector(2, 0, 2)
		set text of world screen "garage_terminal" element "ws_status" to "&a✔ Deployed Cyber Rover GT for %player%!"
	if "%element%" is "btn_gun":
		give player gecko:pulse_carbine 1
		set {carbine_ammo::%player%} to 24
		set text of world screen "garage_terminal" element "ws_status" to "&e✔ Issued Pulse Carbine (24/24) to %player%!"
	if "%element%" is "btn_dummy":
		spawn entity husk at location of player ~~ vector(0, 0, 6)
		set text of world screen "garage_terminal" element "ws_status" to "&d✔ Target spawned — aim for the HEAD!"
	if "%element%" is "tgl_grav":
		set {_low} to value of world screen "garage_terminal" element "tgl_grav"
		if "%{_low}%" is "true":
			set gravity of all players to 0.025
			set text of world screen "garage_terminal" element "ws_status" to "&b✔ Moon Gravity (0.025) enabled!"
		else:
			reset gravity of all players
			set text of world screen "garage_terminal" element "ws_status" to "&7Standard Gravity restored."
	if "%element%" is "btn_close":
		remove world screen "garage_terminal"

command /scale_demo [mode: text]:
	if arg-1 is "giant":
		# 2.5x visual & physical titan with extended reach and step height
		set scale of player to 2.5
		set reach of player to 9
		set step height of player to 1.6
		send "&eTitan mode: &fscale 2.5x, reach 9 blocks, step height 1.6!" to player
	else if arg-1 is "boss_visual":
		# Huge 2.2x visual model, while keeping standard 0.6x1.8 player hitbox for doors!
		set scale of player to 1.0 visual 2.2 hitbox 0.6x1.8 eye_height 1.62
		send "&dVisual Boss mode: &fvisual 2.2x, physical hitbox 0.6x1.8 (fits through 2-block doors)!" to player
	else if arg-1 is "mini":
		set scale of player to 0.45
		set step height of player to 1.0
		send "&bMini mode: &fscale 0.45x (walks through 1-block gaps)!" to player
	else:
		reset scale of player
		reset reach of player
		reset gravity of player
		reset step height of player
		send "&aAll physical scale, hitbox, reach & gravity modifiers reset. &7Usage: /scale_demo <giant|boss_visual|mini|reset>" to player
