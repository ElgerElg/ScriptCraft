# ==============================================================================
#  gecko.sc — Full showcase of the GeckoLib / Blockbench 3D engine and RP mechanics
#  Enable: /sc enable gecko   |   Reload resources: /sc reload resources
#  In-game showcase command: /gecko (opens an interactive 3D terminal with all demos)
#
#  What this single script demonstrates:
#   1. Custom 3D mobs, bosses, and turrets with no slot limit (define entity)
#   2. Animated 3D weapons and items (define item + play item animation)
#   3. 3D armor and RP outfits bound to bones and PlayerAnimator (define armor)
#   4. Animated 3D blocks and furniture (define block + play block animation)
#   5. Emissive textures (_glowmask.png) and particles from bones/locators
#   6. Fake player NPCs with skins and PlayerAnimator animations (spawn npc)
#   7. 3D attachments (Props) to player and NPC bones (attach prop — shoulder drone)
#   8. Auto-registration of custom .ogg sounds WITHOUT manual sounds.json
#   9. Smooth cinematic spline camera flythroughs (play cutscene)
# ==============================================================================

namespace gecko

# ------------------------------------------------------------------------------
#  1. CUSTOM 3D MOBS, BOSSES, AND TURRETS (NO SLOT LIMIT!) + BONE PARTICLES
# ------------------------------------------------------------------------------

define entity cyber_guardian:
	name: "&b&lCyber Guardian"
	ai: hostile
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	animation: "gecko:cyber_guardian"
	idle_animation: "idle"
	walk_animation: "walk"
	attack_animation: "attack"
	spawn_animation: "roar"
	health: 120
	speed: 0.27
	damage: 8
	attack_range: 3.0
	follow_range: 28
	hitbox: 1.3x2.6
	scale: 1.15
	glow: true
	particle_bone: "core_locator=end_rod"
	# Automatically creates gecko:cyber_guardian_spawn_egg with these HEX colors!
	spawn_egg: "#0F172A #38BDF8"

define entity plasma_turret:
	name: "&eAuto-Turret 'Sentinel-4'"
	ai: turret
	model: "gecko:plasma_turret"
	texture: "gecko:textures/entity/plasma_turret.png"
	animation: "gecko:plasma_turret"
	idle_animation: "idle"
	attack_animation: "attack"
	health: 60
	damage: 6
	attack_range: 14
	hitbox: 1.0x1.5
	scale: 1.0
	glow: true
	particle_bone: "muzzle_locator=electric_spark"
	spawn_egg: "#422006 #FACC15"

# ------------------------------------------------------------------------------
#  2. ANIMATED 3D WEAPONS (DEFINE ITEM + .GEO.JSON + _GLOWMASK.PNG)
# ------------------------------------------------------------------------------

define item plasma_rifle:
	name: "&bPlasma Rifle MK-II"
	lore: "&7Hold RMB — aim and charge core\n&7Release RMB — plasma shot with recoil\n&71st person: GeckoLib | 3rd person: PlayerAnimator"
	stack: 1
	damage: 7
	model: "gecko:plasma_rifle"
	texture: "gecko:textures/item/plasma_rifle.png"
	animation: "gecko:plasma_rifle"
	idle_animation: "idle"
	scale: 1.0
	# Dual hold-RMB animation (v1.2.0):
	# the player sees the 3D rifle aiming in 1st person, while others see a shooter stance via PlayerAnimator!
	hold: true
	hold_geo_animation: "aim"
	hold_geo_view: first_person
	hold_player_animation: "gecko:rifle_aim"
	hold_player_view: third_person
	release_geo_animation: "shoot"

# ------------------------------------------------------------------------------
#  3. 3D ARMOR AND COSMETICS (SYNCED WITH PLAYER BONES AND PLAYERANIMATOR)
# ------------------------------------------------------------------------------

define armor exo_helmet:
	name: "&bExo-Helmet 'Vanguard'"
	slot: helmet
	defense: 4
	toughness: 2.0
	lore: "&7Glowing visor (_glowmask.png)\n&7Follows head rotation in RP emotes"
	model: "gecko:exo_armor"
	texture: "gecko:textures/armor/exo_armor.png"
	animation: "gecko:exo_armor"
	idle_animation: "idle"

define armor exo_chestplate:
	name: "&bReactor Exo-Chestplate"
	slot: chestplate
	defense: 8
	toughness: 3.0
	lore: "&7Pulsing dorsal reactor\n&7Arm sync with PlayerAnimator"
	model: "gecko:exo_armor"
	texture: "gecko:textures/armor/exo_armor.png"
	animation: "gecko:exo_armor"
	idle_animation: "idle"

# ------------------------------------------------------------------------------
#  4. ANIMATED 3D BLOCK / FURNITURE (DEFINE BLOCK + .GEO.JSON)
# ------------------------------------------------------------------------------

define block holo_terminal:
	name: "&3Holographic Terminal"
	hardness: 3.0
	resistance: 8.0
	light: 12
	full: false
	facing: horizontal
	tool: pickaxe
	model: "gecko:holo_terminal"
	texture: "gecko:textures/block/holo_terminal.png"
	animation: "gecko:holo_terminal"
	idle_animation: "idle"
	scale: 1.0

# ------------------------------------------------------------------------------
#  INTERACTION: FIRING THE 3D RIFLE AND OPENING THE 3D TERMINAL
# ------------------------------------------------------------------------------

on right click:
	# 1) If clicking the 3D holo_terminal block — spin its cube and open the menu
	if "%block%" is "gecko:holo_terminal":
		cancel event
		play block animation "activate" at targeted block once speed 1.2
		# Custom .ogg sound from assets/gecko/sounds/terminal_boot.ogg WITHOUT sounds.json!
		play sound gecko:terminal_boot at location of targeted block with volume 0.9 pitch 1.0
		spawn particle end_rod at player count 14 speed 0.04
		GeckoOpenHub(player)
		stop

	# 2) Hold and release RMB with the 3D plasma_rifle: charge core and fire a powerful shot!
on using "gecko:plasma_rifle":
	if %use_ticks% is 10:
		play sound block.beacon.ambient to player with volume 0.6 pitch 1.6
		send action bar "&b⚡ Plasma core charged — release RMB to fire!" to player

on stop using "gecko:plasma_rifle":
	play sound gecko:plasma_shot at player with volume 0.9 pitch 1.05
	shake camera of player with intensity 0.9 for 5 ticks
	spawn particle electric_spark at player count 20 speed 0.16
	if "%targeted entity%" is not "":
		if %use_ticks% >= 10:
			push targeted entity away from player with force 1.25
			spawn particle end_rod at player count 18 speed 0.1
		else:
			push targeted entity away from player with force 0.7
			spawn particle end_rod at player count 10 speed 0.07

# ------------------------------------------------------------------------------
#  6. FAKE PLAYER NPC DIALOGUES AND EMOTES (2.1)
# ------------------------------------------------------------------------------

on npc click "commander":
	make npc "commander" look at player
	play npc animation "gecko:npc_salute" on npc "commander" speed 1.0
	play sound gecko:terminal_boot to player with volume 0.7 pitch 1.2
	send "&b[Commander Vex] &fAt ease, &e%player%&f! Grab your 3D gear or run &b/gecko&f!" to player

on npc attack "commander":
	play npc animation "gecko:npc_wave" on npc "commander" speed 1.2
	send action bar "&eCommander Vex: &fHey, easy with that plasma, soldier!" to player

# ------------------------------------------------------------------------------
#  MAIN SHOWCASE COMMAND: /gecko [menu|kit|boss|turret|npc|drone|cutscene|clear]
# ------------------------------------------------------------------------------

command /gecko [text]:
	permission: 2
	aliases: gecko3d, g3d
	if arg-1 is not set or arg-1 is "menu" or arg-1 is "hub":
		GeckoOpenHub(player)
		stop
	if arg-1 is "kit" or arg-1 is "items":
		GeckoGiveKit(player)
		stop
	if arg-1 is "boss":
		GeckoSpawnBoss(player)
		stop
	if arg-1 is "turret":
		GeckoSpawnTurret(player)
		stop
	if arg-1 is "npc":
		GeckoSpawnCommander(player)
		stop
	if arg-1 is "drone" or arg-1 is "prop":
		GeckoToggleDrone(player)
		stop
	if arg-1 is "cutscene" or arg-1 is "cam":
		GeckoPlayCutscene(player)
		stop
	if arg-1 is "clear":
		GeckoClearAll(player)
		stop
	send "&bUsage: &f/gecko [menu | kit | boss | turret | npc | drone | cutscene | clear]" to player

# ------------------------------------------------------------------------------
#  SHOWCASE FUNCTIONS AND INTERACTIVE 3D MENU
# ------------------------------------------------------------------------------

function GeckoOpenHub(p: player):
	open screen "GeckoLib 3D Terminal" to p:
		box at 0 0 size 336x204 anchor center color #E80B1220 border #FF38BDF8 radius 8 layer 0
		box at 0 -84 size 336x26 anchor center color #660EA5E9 radius 8 layer 1
		text "&b&l◈ SCRIPTCRAFT × GECKOLIB 3D SHOWCASE" at 0 -88 anchor center shadow layer 2

		# Live 3D render of a custom .geo.json boss right inside the GUI!
		box at -98 8 size 118x136 anchor center color #88090D16 border #FF1E293B radius 6 layer 1
		text "&73D Boss Preview" at -98 -52 anchor center layer 2
		entity "gecko:cyber_guardian" at -98 56 scale 34 anchor center spin right speed 28 layer 3

		# Demo buttons for each of the 9 features
		button "&b⚔ Give 3D Kit (weapon + armor + block)" at 64 -46 size 192x20 anchor center run GeckoGiveKit(player) tooltip "&7Gives:%nl%&f• 3D Plasma Rifle%nl%&f• 3D Exo-Helmet and Exo-Chestplate%nl%&f• 3D Holographic Terminal"
		button "&c☠ Summon 3D Boss 'Cyber Guardian'" at 64 -22 size 192x20 anchor center run GeckoSpawnBoss(player) tooltip "&7Custom mob with no slot limit!%nl%&7Glowing core + locator particles"
		button "&e⚙ Place 3D Turret (AI: turret)" at 64 2 size 192x20 anchor center run GeckoSpawnTurret(player) tooltip "&7Automatically targets monsters%nl%&7and plays barrel recoil animation"
		button "&a👤 Spawn RP-NPC 'Commander Vex'" at 64 26 size 192x20 anchor center run GeckoSpawnCommander(player) tooltip "&7Fake player with skin, 3D armor%nl%&7and PlayerAnimator emotes on RMB!"
		button "&d🛸 Shoulder Drone (3D Prop)" at 14 50 size 92x20 anchor center run GeckoToggleDrone(player) keep open tooltip "&7Attaches a 3D drone model to the body bone"
		button "&3🎬 Cutscene (Flythrough)" at 114 50 size 92x20 anchor center run GeckoPlayCutscene(player) tooltip "&7Smooth spline camera flythrough around you"
		button "&7✖ Clear Mobs / NPCs / Props" at 64 76 size 192x18 anchor center run GeckoClearAll(player) keep open

function GeckoGiveKit(p: player):
	give p gecko:plasma_rifle 1
	give p gecko:holo_terminal 2
	give p gecko:cyber_guardian_spawn_egg 2
	give p gecko:plasma_turret_spawn_egg 2
	set slot helmet of p to 1 gecko:exo_helmet
	set slot chestplate of p to 1 gecko:exo_chestplate
	play sound gecko:terminal_boot to p with volume 0.9 pitch 1.15
	send "&b[Gecko 3D] &fGiven &ePlasma Rifle&f, &eAuto Spawn Eggs&f, &e3D Exo-Armor &fand &eHolographic Terminal&f!" to p

function GeckoSpawnBoss(p: player):
	spawn geo entity "gecko:cyber_guardian" at p
	play geo animation "roar" on last spawned entity once speed 1.0
	play sound entity.warden.roar at p with volume 0.9 pitch 1.25
	shake camera of p with intensity 2.2 for 16 ticks
	send "&c&l[BOSS] &bCyber Guardian &7summoned! Notice the glowing core and end_rod particles." to p

function GeckoSpawnTurret(p: player):
	spawn geo turret "gecko:plasma_turret" at p
	play sound gecko:terminal_boot at p with volume 0.9 pitch 1.3
	send "&e[Turret] &fAuto-turret deployed! It automatically attacks hostile mobs within a 14-block radius." to p

function GeckoSpawnCommander(p: player):
	spawn npc "commander" at p named "&b★ Commander Vex" skin "gecko:textures/skins/commander.png" wide look true
	equip npc "commander" with chestplate gecko:exo_chestplate
	equip npc "commander" with mainhand gecko:plasma_rifle
	# You can even attach a 3D prop to a fake NPC's bone!
	attach prop "npc_drone" model "gecko:shoulder_drone" animation "hover" to body of npc "commander" offset 6 5 2 scale 0.75
	play npc animation "gecko:npc_salute" on npc "commander" speed 1.0
	play sound gecko:terminal_boot at p with volume 0.8 pitch 1.1
	send "&a[NPC] &fCommander Vex reporting for duty! &eRight-click &fhim for dialogue and an RP salute." to p

function GeckoToggleDrone(p: player):
	if {-gecko_drone::%p%} is set:
		detach prop "drone" from p
		delete {-gecko_drone::%p%}
		send action bar "&7🛸 Shoulder 3D drone disabled" to p
	else:
		set {-gecko_drone::%p%} to 1
		# 7. Attach a 3D model with continuous rotor animation directly to the player's body bone!
		attach prop "drone" model "gecko:shoulder_drone" texture "gecko:textures/entity/shoulder_drone.png" animation "hover" to body of p offset -6 5 2 scale 0.85
		play sound gecko:terminal_boot to p with volume 0.8 pitch 1.4
		send action bar "&d🛸 3D drone attached to shoulder! Press F5 to see it in motion" to p

function GeckoPlayCutscene(p: player):
	close screen of p
	fade screen of p to #000000 in 5 stay 4 out 10 ticks
	play sound gecko:terminal_boot to p with volume 0.9 pitch 0.9
	send title "&3&lCUTSCENE" with subtitle "&7Smooth Catmull-Rom spline flythrough" to p
	# 9. Smooth 360° orbit around the player with automatic gaze focus on the player!
	play cutscene for p points "~0 ~2.2 ~5.5; ~5.2 ~3.6 ~1.5; ~1.5 ~4.0 ~-5.2; ~-5.0 ~2.8 ~-1.0; ~0 ~1.9 ~4.2" for 6 seconds looking at p

function GeckoClearAll(p: player):
	clear all geo entities
	clear all npcs
	clear props of p
	delete {-gecko_drone::%p%}
	stop cutscene for p
	send "&7[Gecko 3D] All 3D entities, fake NPCs, and attachments cleared." to p
