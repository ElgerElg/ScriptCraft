# ==============================================================================
#  loading_screens.sc — Custom Resource Download & Reload Loading Screens
#  Copied DISABLED on first install (-loading_screens.sc).
#  To enable: /sc enable loading_screens
#  To disable: /sc disable loading_screens
#
#  Features (ScriptCraft 1.4.0+):
#   1) Custom initial/incremental resource download screen
#      (on resource download start / on resource download / on resource download finish):
#      live 60+ FPS progress bar (%client_download_percent%), file counter,
#      MB counter, current file name, rotating server tips.
#   2) Custom Minecraft resource-pack reload screen
#      (on resource reload start / on resource reload / on resource reload finish):
#      draws ABOVE Mojang's red LoadingOverlay using layer 100..104 + box fullscreen,
#      distinguishing server resource baking (scriptcraft) from manual F3+T (vanilla).
#   3) Hides ScriptCraft's default top-left resource progress toast via
#      `hide vanilla resource_overlay for player` (and restores it on unload).
#   4) Protects players from taking damage while downloading or reloading resources.
#   5) Preview command: /loadpreview [download|reload|off] (OP / level 2).
# ==============================================================================

on load:
	# --- Basic server branding (customize for your server) ---
	set {-ls_server_name} to "MY SERVER"
	set {-ls_server_sub} to "CUSTOM RESOURCES · 1.20.1"

	# Tips randomly displayed on loading and reload screens
	clear {-ls_tips::*}
	add "Server assets are cached locally — next time you join, downloading will be skipped." to {-ls_tips::*}
	add "Please keep Minecraft open while 3D models, textures and sounds are being applied." to {-ls_tips::*}
	add "Your character is protected from damage while resources are loading." to {-ls_tips::*}
	add "Custom fonts, shaders, sounds and GeckoLib models load automatically." to {-ls_tips::*}
	add "Press F3 + T anytime in-game if you ever need to reload resource packs manually." to {-ls_tips::*}

	# Hide ScriptCraft's default top-left resource overlay for online players
	loop all players:
		hide vanilla resource_overlay for loop-player

on join:
	hide vanilla resource_overlay for player

on unload:
	loop all players:
		remove hud "ls_download" for loop-player
		remove hud "ls_reload" for loop-player
		remove hud "ls_preview" for loop-player
		show vanilla resource_overlay for loop-player

on quit:
	remove hud "ls_download" for player
	remove hud "ls_reload" for player
	remove hud "ls_preview" for player
	delete {-ls_dl_state::%player%}
	delete {-ls_dl_done::%player%}
	delete {-ls_dl_total::%player%}
	delete {-ls_dl_rem::%player%}
	delete {-ls_dl_mb::%player%}
	delete {-ls_dl_file::%player%}
	delete {-ls_rl_title::%player%}
	delete {-ls_rl_sub::%player%}
	delete {-ls_rl_stage::%player%}
	delete {-ls_tip::%player%}
	delete {-ls_preview_active::%player%}

# Protect players from damage while downloading or reloading resources
on player damage:
	if victim is downloading resources or reloading resources:
		cancel event

# ==============================================================================
#  Helper functions (layer 100..104 renders above Mojang's LoadingOverlay)
# ==============================================================================

function LsPickTip(p: player):
	set {_tip} to random element out of {-ls_tips::*}
	if {_tip} is not set:
		set {_tip} to "Preparing server resources..."
	set {-ls_tip::%{_p}%} to {_tip}

# Screen 1: Initial / incremental resource download (cool cyan NanoVG theme)
function LsShowDownloadScreen(p: player):
	LsPickTip({_p})
	hide vanilla resource_overlay for {_p}
	remove hud "ls_reload" for {_p}
	create hud "ls_download" for {_p} enter_anim fade exit_anim fade_out anim_in 220 anim_out 320:
		# Fullscreen background (adapts to any screen resolution cleanly)
		box fullscreen color #FF050811 gradient #FF0C1628 layer 100 id dl_bg design nanovg
		# Soft outer glow around the card
		box at 0 0 size 336x168 anchor center color #2438BDF8 border #4438BDF8 radius 14 blur layer 101 id dl_glow design nanovg idle_anim pulse anim_amp 0.35
		# Main glass card
		box at 0 0 size 324x156 anchor center color #EB0B1220 gradient #EB111C30 border #FF2A4A6F border_width 1 radius 11 shadow layer 102 id dl_card design nanovg
		# Shimmering top accent bar
		box at 0 -76 size 300x3 anchor center color #FF38BDF8 gradient #FF818CF8 horizontal radius 2 layer 103 id dl_accent design nanovg idle_anim shimmer anim_amp 0.8
		# Mode badge
		box at 0 -55 size 178x16 anchor center color #3338BDF8 border #8838BDF8 radius 8 layer 103 id dl_badge_bg design nanovg
		text "dl_badge" "&#7DD3FC&lDOWNLOADING RESOURCES" at 0 -55 anchor center shadow layer 104 scale 0.82
		# Server title & status
		text "dl_title" "&f&l%{-ls_server_name}%" at 0 -33 anchor center shadow layer 104 scale 1.45
		text "dl_sub" "&#94A3B8%{-ls_dl_state::%{_p}%}%" at 0 -13 anchor center shadow layer 104 scale 0.9
		# File counters & live client percentage aligned to bar width (276px)
		text "dl_stats" "&#CBD5E1Downloaded &f%{-ls_dl_done::%{_p}%}%&7/&f%{-ls_dl_total::%{_p}%}%  &#64748B·  &#CBD5E1Left: &#38BDF8%{-ls_dl_rem::%{_p}%}%" at 0 7 size 276x12 anchor center align left shadow layer 104 scale 0.85
		text "dl_pct" "&#38BDF8&l%client_download_percent%%" at 0 7 size 276x12 anchor center align right shadow layer 104 scale 1.0
		# Live 60+ FPS client-driven progress bar
		bar "dl_bar" value client_download_percent max 100 at 0 22 size 276x10 anchor center color #FF38BDF8 background #CC070C17 smooth layer 104 design nanovg
		# Current file & MB strip
		box at 0 43 size 276x18 anchor center color #99070C17 border #5523364D radius 5 layer 103 id dl_file_box design nanovg
		text "dl_file" "&#64748BFile: &#E2E8F0%{-ls_dl_file::%{_p}%}%" at 0 43 size 262x12 anchor center align left shadow layer 104 scale 0.8
		text "dl_mb" "&#94A3B8%{-ls_dl_mb::%{_p}%}%" at 0 43 size 262x12 anchor center align right shadow layer 104 scale 0.8
		# Tip & footer
		text "dl_tip" "&#64748B%{-ls_tip::%{_p}%}%" at 0 64 anchor center shadow layer 104 scale 0.78
		text "dl_footer" "&#475569%{-ls_server_sub}%" at 0 -14 anchor bottom shadow layer 103 scale 0.8

# Screen 2: Minecraft resource reload (warm amber theme drawn above Mojang's LoadingOverlay)
function LsShowReloadScreen(p: player, src: text):
	LsPickTip({_p})
	hide vanilla resource_overlay for {_p}
	if {_src} is "vanilla":
		set {-ls_rl_title::%{_p}%} to "RELOADING RESOURCE PACKS"
		set {-ls_rl_sub::%{_p}%} to "Reloading Minecraft resource packs (F3 + T)..."
	else:
		set {-ls_rl_title::%{_p}%} to "APPLYING SERVER RESOURCES"
		set {-ls_rl_sub::%{_p}%} to "Baking textures, 3D models and sounds from cache..."
	set {-ls_rl_stage::%{_p}%} to "Preparing resource packs..."
	remove hud "ls_download" for {_p}
	create hud "ls_reload" for {_p} enter_anim fade exit_anim fade_out anim_in 180 anim_out 340:
		# Fullscreen background (completely covers Mojang's red reload overlay!)
		box fullscreen color #FF0A090E gradient #FF1A1412 layer 100 id rl_bg design nanovg
		# Soft amber glow
		box at 0 0 size 326x148 anchor center color #22F59E0B border #44F59E0B radius 14 blur layer 101 id rl_glow design nanovg idle_anim pulse anim_amp 0.35
		# Glass card
		box at 0 0 size 314x136 anchor center color #EE121017 gradient #EE1D1714 border #FF8A5A1A border_width 1 radius 11 shadow layer 102 id rl_card design nanovg
		# Shimmering amber top accent
		box at 0 -66 size 290x3 anchor center color #FFF59E0B gradient #FFFBBF24 horizontal radius 2 layer 103 id rl_accent design nanovg idle_anim shimmer anim_amp 0.8
		# Mode badge
		box at 0 -46 size 184x16 anchor center color #33F59E0B border #88F59E0B radius 8 layer 103 id rl_badge_bg design nanovg
		text "rl_badge" "&#FDE68A&l%{-ls_rl_title::%{_p}%}%" at 0 -46 anchor center shadow layer 104 scale 0.82
		# Title & subtitle
		text "rl_title" "&f&l%{-ls_server_name}%" at 0 -24 anchor center shadow layer 104 scale 1.4
		text "rl_sub" "&#D6C7B2%{-ls_rl_sub::%{_p}%}%" at 0 -4 anchor center shadow layer 104 scale 0.88
		# Current stage & live client reload %
		text "rl_stage" "&#CBD5E1%{-ls_rl_stage::%{_p}%}%" at 0 16 size 264x12 anchor center align left shadow layer 104 scale 0.82
		text "rl_pct" "&#FBBF24&l%client_reload_percent%%" at 0 16 size 264x12 anchor center align right shadow layer 104 scale 1.0
		# Live 60+ FPS client-driven reload bar
		bar "rl_bar" value client_reload_percent max 100 at 0 30 size 264x10 anchor center color #FFF59E0B background #CC0C0A10 smooth layer 104 design nanovg
		# Tip & footer
		text "rl_tip" "&#78716C%{-ls_tip::%{_p}%}%" at 0 51 anchor center shadow layer 104 scale 0.78
		text "rl_footer" "&#57534E%{-ls_server_sub}%" at 0 -14 anchor bottom shadow layer 103 scale 0.8

# ==============================================================================
#  1. Resource Download Events (first join or new server files)
# ==============================================================================

on resource download start:
	set {-ls_dl_state::%player%} to "Downloading server files to local cache..."
	set {-ls_dl_done::%player%} to "%downloaded%"
	set {-ls_dl_total::%player%} to "%total%"
	set {-ls_dl_rem::%player%} to "%remaining%"
	set {-ls_dl_mb::%player%} to "%downloaded_mb% / %total_mb% MB"
	set {-ls_dl_file::%player%} to "%file_name%"
	LsShowDownloadScreen(player)

on resource download:
	set {-ls_dl_done::%player%} to "%downloaded%"
	set {-ls_dl_total::%player%} to "%total%"
	set {-ls_dl_rem::%player%} to "%remaining%"
	set {-ls_dl_mb::%player%} to "%downloaded_mb% / %total_mb% MB"
	if "%file_name%" is not "":
		set {-ls_dl_file::%player%} to "%file_name%"

on resource download finish:
	set {-ls_dl_state::%player%} to "Download complete! Applying resources..."
	set {-ls_dl_done::%player%} to "%total%"
	set {-ls_dl_total::%player%} to "%total%"
	set {-ls_dl_rem::%player%} to "0"
	set {-ls_dl_mb::%player%} to "%total_mb% / %total_mb% MB"
	set {-ls_dl_file::%player%} to "Done"
	# If Minecraft doesn't start a resource reload immediately afterwards,
	# fade out the download screen smoothly after ~1 second.
	wait 22 ticks
	if player is not downloading resources:
		if player is not reloading resources:
			remove hud "ls_download" for player

# ==============================================================================
#  2. Minecraft Resource Reload Events (cache mount / F3+T / /sc reload)
# ==============================================================================

on resource reload start:
	LsShowReloadScreen(player, "%reload_source%")

on resource reload:
	set {_rp} to reload percent of player
	if {_rp} < 30:
		set {-ls_rl_stage::%player%} to "Reading cache and resource packs..."
	else if {_rp} < 70:
		set {-ls_rl_stage::%player%} to "Baking 3D models, blocks and textures..."
	else if {_rp} < 92:
		set {-ls_rl_stage::%player%} to "Loading audio files and shaders..."
	else:
		set {-ls_rl_stage::%player%} to "Finalizing synchronization..."

on resource reload finish:
	set {-ls_rl_stage::%player%} to "Ready! Entering the world..."
	wait 8 ticks
	if player is not reloading resources:
		remove hud "ls_reload" for player
		if player is not downloading resources:
			remove hud "ls_download" for player

# ==============================================================================
#  3. Live In-Game Preview Command (OP / permission level 2)
#     /loadpreview download  — preview the download screen (0 -> 100%)
#     /loadpreview reload    — preview the resource reload screen (0 -> 100%)
#     /loadpreview off       — close preview immediately
# ==============================================================================

command /loadpreview [text]:
	permission: 2
	trigger:
		set {_mode} to arg-1
		if {_mode} is not set:
			set {_mode} to "download"
		if {_mode} is "off" or "stop" or "close":
			delete {-ls_preview_active::%player%}
			remove hud "ls_preview" for player
			remove hud "ls_download" for player
			remove hud "ls_reload" for player
			send "&a[loading_screens] Preview screen closed." to player
			stop
		set {-ls_preview_active::%player%} to true
		LsPickTip(player)
		if {_mode} is "reload" or "rl":
			set {-ls_prev_pct::%player%} to 0
			set {-ls_prev_stage::%player%} to "Reading cache and resource packs..."
			create hud "ls_preview" for player enter_anim fade exit_anim fade_out anim_in 180 anim_out 340:
				box fullscreen color #FF0A090E gradient #FF1A1412 layer 100 id p_rl_bg design nanovg
				box at 0 0 size 326x148 anchor center color #22F59E0B border #44F59E0B radius 14 blur layer 101 id p_rl_glow design nanovg idle_anim pulse anim_amp 0.35
				box at 0 0 size 314x136 anchor center color #EE121017 gradient #EE1D1714 border #FF8A5A1A border_width 1 radius 11 shadow layer 102 id p_rl_card design nanovg
				box at 0 -66 size 290x3 anchor center color #FFF59E0B gradient #FFFBBF24 horizontal radius 2 layer 103 id p_rl_acc design nanovg idle_anim shimmer anim_amp 0.8
				box at 0 -46 size 184x16 anchor center color #33F59E0B border #88F59E0B radius 8 layer 103 id p_rl_bdg design nanovg
				text "p_rl_badge" "&#FDE68A&lAPPLYING SERVER RESOURCES" at 0 -46 anchor center shadow layer 104 scale 0.82
				text "p_rl_title" "&f&l%{-ls_server_name}%" at 0 -24 anchor center shadow layer 104 scale 1.4
				text "p_rl_sub" "&#D6C7B2Baking textures, 3D models and sounds from cache..." at 0 -4 anchor center shadow layer 104 scale 0.88
				text "p_rl_stage" "&#CBD5E1%{-ls_prev_stage::%player%}%" at 0 16 size 264x12 anchor center align left shadow layer 104 scale 0.82
				text "p_rl_pct" "&#FBBF24&l%{-ls_prev_pct::%player%}%%" at 0 16 size 264x12 anchor center align right shadow layer 104 scale 1.0
				bar "p_rl_bar" value {-ls_prev_pct::%player%} max 100 at 0 30 size 264x10 anchor center color #FFF59E0B background #CC0C0A10 smooth layer 104 design nanovg
				text "p_rl_tip" "&#78716C%{-ls_tip::%player%}%" at 0 51 anchor center shadow layer 104 scale 0.78
				text "p_rl_ftr" "&#57534E%{-ls_server_sub}%  ·  PREVIEW" at 0 -14 anchor bottom shadow layer 103 scale 0.8
			loop 20 times:
				if {-ls_preview_active::%player%} is not set:
					stop
				set {_v} to loop-number * 5
				set {-ls_prev_pct::%player%} to {_v}
				if {_v} >= 95:
					set {-ls_prev_stage::%player%} to "Ready! Entering the world..."
				else if {_v} >= 70:
					set {-ls_prev_stage::%player%} to "Loading audio files and shaders..."
				else if {_v} >= 30:
					set {-ls_prev_stage::%player%} to "Baking 3D models, blocks and textures..."
				wait 3 ticks
			wait 12 ticks
			remove hud "ls_preview" for player
			delete {-ls_preview_active::%player%}
			stop
		# Download screen preview
		set {-ls_prev_pct::%player%} to 0
		set {-ls_prev_done::%player%} to 0
		set {-ls_prev_rem::%player%} to 200
		set {-ls_prev_mb::%player%} to "0.0 / 84.5 MB"
		set {-ls_prev_file::%player%} to "holo_terminal.geo.json"
		create hud "ls_preview" for player enter_anim fade exit_anim fade_out anim_in 220 anim_out 320:
			box fullscreen color #FF050811 gradient #FF0C1628 layer 100 id p_dl_bg design nanovg
			box at 0 0 size 336x168 anchor center color #2438BDF8 border #4438BDF8 radius 14 blur layer 101 id p_dl_glow design nanovg idle_anim pulse anim_amp 0.35
			box at 0 0 size 324x156 anchor center color #EB0B1220 gradient #EB111C30 border #FF2A4A6F border_width 1 radius 11 shadow layer 102 id p_dl_card design nanovg
			box at 0 -76 size 300x3 anchor center color #FF38BDF8 gradient #FF818CF8 horizontal radius 2 layer 103 id p_dl_acc design nanovg idle_anim shimmer anim_amp 0.8
			box at 0 -55 size 178x16 anchor center color #3338BDF8 border #8838BDF8 radius 8 layer 103 id p_dl_bdg design nanovg
			text "p_dl_badge" "&#7DD3FC&lDOWNLOADING RESOURCES" at 0 -55 anchor center shadow layer 104 scale 0.82
			text "p_dl_title" "&f&l%{-ls_server_name}%" at 0 -33 anchor center shadow layer 104 scale 1.45
			text "p_dl_sub" "&#94A3B8Downloading server files to local cache..." at 0 -13 anchor center shadow layer 104 scale 0.9
			text "p_dl_stats" "&#CBD5E1Downloaded &f%{-ls_prev_done::%player%}%&7/&f200  &#64748B·  &#CBD5E1Left: &#38BDF8%{-ls_prev_rem::%player%}%" at 0 7 size 276x12 anchor center align left shadow layer 104 scale 0.85
			text "p_dl_pct" "&#38BDF8&l%{-ls_prev_pct::%player%}%%" at 0 7 size 276x12 anchor center align right shadow layer 104 scale 1.0
			bar "p_dl_bar" value {-ls_prev_pct::%player%} max 100 at 0 22 size 276x10 anchor center color #FF38BDF8 background #CC070C17 smooth layer 104 design nanovg
			box at 0 43 size 276x18 anchor center color #99070C17 border #5523364D radius 5 layer 103 id p_dl_fbox design nanovg
			text "p_dl_file" "&#64748BFile: &#E2E8F0%{-ls_prev_file::%player%}%" at 0 43 size 262x12 anchor center align left shadow layer 104 scale 0.8
			text "p_dl_mb" "&#94A3B8%{-ls_prev_mb::%player%}%" at 0 43 size 262x12 anchor center align right shadow layer 104 scale 0.8
			text "p_dl_tip" "&#64748B%{-ls_tip::%player%}%" at 0 64 anchor center shadow layer 104 scale 0.78
			text "p_dl_ftr" "&#475569%{-ls_server_sub}%  ·  PREVIEW" at 0 -14 anchor bottom shadow layer 103 scale 0.8
		loop 20 times:
			if {-ls_preview_active::%player%} is not set:
				stop
			set {_v} to loop-number * 5
			set {_done} to loop-number * 10
			set {_rem} to 200 - {_done}
			set {_mb} to round({_v} * 0.845 * 10) / 10
			set {-ls_prev_pct::%player%} to {_v}
			set {-ls_prev_done::%player%} to {_done}
			set {-ls_prev_rem::%player%} to {_rem}
			set {-ls_prev_mb::%player%} to "%{_mb}% / 84.5 MB"
			if {_v} >= 80:
				set {-ls_prev_file::%player%} to "ambient_theme.ogg"
			else if {_v} >= 50:
				set {-ls_prev_file::%player%} to "cyber_guardian.geo.json"
			else if {_v} >= 25:
				set {-ls_prev_file::%player%} to "plasma_rifle.png"
			wait 3 ticks
		wait 14 ticks
		remove hud "ls_preview" for player
		delete {-ls_preview_active::%player%}
