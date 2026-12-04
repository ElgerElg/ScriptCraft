# bag.sc is copied disabled. To enable: /sc enable bag
# E opens the bag. The hotbar stays vanilla.

on receive:
	if {-handing::%player%} is %item%:
		delete {-handing::%player%}
		stop
	cancel event
	add %amount% to {bag::%player%::%item%}

on open inventory:
	cancel event
	open screen "Bag" to player:
		text "&6Bag" at 0, -90
		list from {bag::%player%::*} vertical at 0, 0 size 180x160 header "&7Item" select:
			row "&f%loop-index% &8x%loop-value%" run "/bag take %loop-index%"
		button "Close" at 0, 100 size 80x20 close

command /bag take <text>:
	permission: 0
	if {bag::%player%::%arg-1%} >= 1:
		set {-handing::%player%} to arg-1
		remove 1 from {bag::%player%::%arg-1%}
		if {bag::%player%::%arg-1%} < 1:
			delete {bag::%player%::%arg-1%}
		give player %arg-1% 1
	else:
		send "&cEmpty" to player
