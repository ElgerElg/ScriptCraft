# ==========================================================
# ScriptCraft v1.2.4 — Custom Skins, HD, Layers, Glow & Capes
# Enable in Studio or via /sc enable skins, then run /skins
# ==========================================================

namespace gecko

# 1. Skin presets (define skin <id>:)
# Supports resource files, direct HTTPS PNG URLs, or player nicknames!

define skin mtf_commander:
	name: "MTF Commander"
	texture: "gecko:textures/skins/commander.png"
	model: steve
	glow: "gecko:textures/skins/commander_glow.png"
	cape: "gecko:textures/capes/scriptcraft_cape.png"

define skin phantom_hd:
	name: "Phantom Agent (128x128 HD + Translucent)"
	texture: "gecko:textures/skins/phantom_agent.png"
	model: alex
	translucent: true
	glow: "gecko:textures/skins/commander_glow.png"

define skin notch_classic:
	name: "Notch (Nickname Lookup)"
	nick: "Notch"
	model: steve

# 2. Interactive 3D Skin Wardrobe Menu (/skins)
command /skins [text]:
	auto tab complete: true
	if arg-1 is "reset":
		reset skin of player
		send "&aYour skin, layers, glow, and cape were reset to default." to player
		stop
	if arg-1 is "copy":
		if targeted player is set:
			set skin of player to skin of targeted player
			send "&bCopied skin from &f%targeted player%&b!" to player
		else:
			send "&cLook at another player to copy their skin." to player
		stop
	OpenSkinWardrobe(player)

function OpenSkinWardrobe(p: player):
	open screen "&b3D Skin Wardrobe" to p:
		box at 0 0 size 320x210 anchor center color #EE0F172A border #FF38BDF8 radius 8 layer 0
		text "&b&lSCRIPTCRAFT SKIN STUDIO" at 0 -92 anchor center shadow layer 2

		# Live 3D preview of the player's current custom skin (including HD, alpha, layers, glow & cape!)
		box at -92 6 size 106x154 anchor center color #AA1E293B border #FF334155 radius 6 layer 1
		player "%p%" at -92 10 size 92x136 anchor center scale 46 look cursor id "wardrobe_preview" layer 2
		text "&7Model: &f%skin model of p%" at -92 74 anchor center id "lbl_model" layer 2

		# Preset & source buttons
		button "&bMTF Commander (Glow+Cape)" at 48 -64 size 164x18 anchor center hover_anim lift run SkinApplyPreset(player, "gecko:mtf_commander") keep open layer 2
		button "&3Phantom 128x128 (HD+Alpha)" at 48 -42 size 164x18 anchor center hover_anim lift run SkinApplyPreset(player, "gecko:phantom_hd") keep open layer 2
		button "&eSkin by Nick: Notch" at 48 -20 size 164x18 anchor center hover_anim lift run SkinApplyNick(player, "Notch") keep open layer 2

		# Layered RP Outfit (keeps the player's own face & hair!)
		button "&a+ Wear RP Tactical Vest Layer" at 48 4 size 164x18 anchor center hover_anim scale run SkinToggleVest(player) keep open layer 2

		# Arm model & Cape toggles
		button "&fSteve (4px)" at 6 28 size 80x18 anchor center run SkinSetModel(player, "steve") keep open layer 2
		button "&fAlex (3px)" at 90 28 size 80x18 anchor center run SkinSetModel(player, "alex") keep open layer 2

		button "&6Equip Cape" at 6 50 size 80x18 anchor center run SkinEquipCape(player) keep open layer 2
		button "&cReset All" at 90 50 size 80x18 anchor center run SkinResetAll(player) keep open layer 2

		# Direct Nickname / URL input
		input "skin_src_input" at 24 76 size 116x18 anchor center placeholder "Nick or https://...png" layer 2
		button "&bApply" at 108 76 size 44x18 anchor center run SkinApplyCustomInput(player) keep open layer 2

on input "skin_src_input":
	set {-wardrobe_input::%player%} to "%value%"

function SkinApplyPreset(p: player, presetId: text):
	set skin of p to presetId
	set text of screen "lbl_model" for p to "&7Model: &f%skin model of p%"
	play sound item.armor.equip_diamond to p with volume 0.8 pitch 1.1

function SkinApplyNick(p: player, nick: text):
	set skin of p to nick
	set text of screen "lbl_model" for p to "&7Model: &f%skin model of p%"
	play sound ui.button.click to p with volume 0.6 pitch 1.2

function SkinToggleVest(p: player):
	if {-vest_on::%p%} is true:
		remove skin layer "gecko:textures/skins/tac_vest_layer.png" from p
		set {-vest_on::%p%} to false
		send action bar "&eRemoved RP Tactical Vest layer" to p
	else:
		add skin layer "gecko:textures/skins/tac_vest_layer.png" to p
		set {-vest_on::%p%} to true
		send action bar "&aEquipped RP Tactical Vest over your own skin!" to p
	play sound item.armor.equip_leather to p with volume 0.9 pitch 1.0

function SkinSetModel(p: player, mdl: text):
	set skin model of p to mdl
	set text of screen "lbl_model" for p to "&7Model: &f%skin model of p%"
	play sound ui.button.click to p with volume 0.6 pitch 1.2

function SkinEquipCape(p: player):
	set cape of p to "gecko:textures/capes/scriptcraft_cape.png"
	play sound item.armor.equip_elytra to p with volume 0.8 pitch 1.1

function SkinResetAll(p: player):
	reset skin of p
	delete {-vest_on::%p%}
	set text of screen "lbl_model" for p to "&7Model: &fauto"
	play sound block.beacon.deactivate to p with volume 0.6 pitch 1.2

function SkinApplyCustomInput(p: player):
	if {-wardrobe_input::%p%} is set:
		if {-wardrobe_input::%p%} is not empty:
			set skin of p to {-wardrobe_input::%p%}
			send action bar "&aApplied custom skin: &f%{-wardrobe_input::%p%}%" to p
			play sound entity.experience_orb.pickup to p with volume 0.7 pitch 1.2
