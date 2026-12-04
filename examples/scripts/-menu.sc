# ==========================================================
#  menu.sc — shop screen. Copied disabled (-menu.sc): /sc enable menu
#  Screen elements; all optional trailing clauses can be combined:
#    text "..."   at X Y   anchor ...   color #RRGGBB   shadow   layer N
#    button "..." at X Y   size WxH     anchor ...      run "/command"  or  close   layer N
#    slot item [amount] at X Y  anchor ...  size WxH  layer N
#    slot hotbar N | slot image "ns:textures/....png" | slot text "..."
#    image "ns:textures/....png" at X Y  size WxH  texture WxH  anchor ...  color #RRGGBB  layer N
#    bar "name" value ... max ... at X Y size WxH anchor ... direction ... fill "..." background ... text "..." layer N
#    hotbar id name color #RRGGBB layer N
#  anchor: top_left, top, top_right, left, center, right, bottom_left, bottom, bottom_right
#  layer: higher = on top. at X Y is relative to anchor; negative is left or up.
#  Images from scriptcraft/resources/assets/<ns>/textures/gui/ are sent automatically by the server.
#  Coins — the {coins::%player%} variable from welcome.sc.
# ==========================================================

command /menu:
	aliases: shop, lavka
	if {coins::%player%} is not set:
		set {coins::%player%} to 0
	open screen "Shop" to player:
		image "example:textures/gui/menu_banner.png" at 0, -92 size 160x32 texture 128x32 layer 0
		text "&e%player%" at 0, -68 color #FFD700 shadow layer 2
		text "Coins: %{coins::%player%}%" at 0, -54 color #FFFFFF shadow layer 2 id coins_label
		bar "purse" value {coins::%player%} max 100 at 0, -40 size 120x6 color #FFD700 background #40000000 layer 1
		slot example:ruby 1 at -60, -12 layer 1
		text "8" at -60, 6 color #FFD700 layer 2
		slot diamond 1 at -20, -12 layer 1
		text "15" at -20, 6 color #55FFFF layer 2
		slot bread 8 at 20, -12 layer 1
		text "3" at 20, 6 color #FFAA00 layer 2
		slot example:ruby_block 1 at 60, -12 layer 1
		text "20" at 60, 6 color #FF5555 layer 2
		button "Ruby" at -60, 28 size 52x20 run "/order ruby" layer 3
		button "Diamond" at -20, 28 size 52x20 run "/order diamond" layer 3
		button "Bread" at 20, 28 size 52x20 run "/order bread" layer 3
		button "Block" at 60, 28 size 52x20 run "/order block" layer 3
		button "Heal (10)" at 0, 54 size 140x20 run "/order heal" layer 3
		button "Close" at 0, 78 size 100x20 close layer 3
		text "%script%" at -4, -4 anchor bottom_right color #808080 layer 4

# arg-1 — single word: ruby, diamond, bread, block, heal.
command /order <text>:
	aliases: buy
	if {coins::%player%} is not set:
		set {coins::%player%} to 0
	if arg-1 is "ruby":
		if {coins::%player%} < 8:
			send "&cYou need 8 coins, you have %{coins::%player%}%" to player
		else:
			remove 8 from {coins::%player%}
			give player example:ruby 1
			send "&aPurchased a ruby. Remaining: %{coins::%player%}%" to player
	else if arg-1 is "diamond":
		if {coins::%player%} < 15:
			send "&cYou need 15 coins." to player
		else:
			remove 15 from {coins::%player%}
			give player diamond 1
			send "&bPurchased a diamond. Remaining: %{coins::%player%}%" to player
	else if arg-1 is "bread":
		if {coins::%player%} < 3:
			send "&cYou need 3 coins." to player
		else:
			remove 3 from {coins::%player%}
			give player bread 8
			send "&6Bread given. Remaining: %{coins::%player%}%" to player
	else if arg-1 is "block":
		if {coins::%player%} < 20:
			send "&cYou need 20 coins." to player
		else:
			remove 20 from {coins::%player%}
			give player example:ruby_block 1
			send "&cBlock given. Remaining: %{coins::%player%}%" to player
	else if arg-1 is "heal":
		if {coins::%player%} < 10:
			send "&cHealing costs 10 coins." to player
		else:
			remove 10 from {coins::%player%}
			heal player
			feed player
			send "&aYou're healed up. Remaining: %{coins::%player%}%" to player
	else:
		send "&7Unknown item: %arg-1%. Shop: /menu" to player

command /announce:
	permission: 2
	aliases: shout
	set {-msg} to "%args%"
	if {-msg} is "":
		set {-msg} to "%player% is calling everyone nearby!"
	open screen "Announcement" to players in radius 16 of player:
		box at 0, 0 size 220x74 color #CC0F172A border #FFD700 border_width 1 radius 6 shadow layer 0
		text "&6&lAnnouncement from %player%" at 0, -22 color #FFD700 shadow layer 2
		text "&f%{-msg}%" at 0, -4 color #FFFFFF shadow layer 2
		button "Got it" at 0, 18 size 110x18 close layer 3
