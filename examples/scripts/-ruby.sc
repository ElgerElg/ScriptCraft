# ==========================================================
#  ruby.sc — свои блоки, мульти-формы, хамелеоны, напитки и яйца призыва (v1.2.0)
#  Копируется выключенным: /sc enable ruby
#  id только латиницей. Русское название — через name: или lang.
#  Ресурсы: scriptcraft/resources/assets/example/  (модели, текстуры, lang)
#  Дроп и теги: scriptcraft/resources/data/
#  Новый define виден сразу после /sc reload (временный слот).
#  Настоящий id example:ruby_block — после перезапуска сервера и клиента.
#  Технический id в F3 смотри в /sc ids. Выдать набор: /ruby.
#
#  define block <id>:          все строки ниже необязательны
#    name: "текст"
#    hardness: 1.5             resistance: 6
#    sound: stone | wood | metal | glass | grass | sand | wool | gravel
#    light: 0..15              redstone_power: 0..15
#    requires_tool: true | false
#    facing: none | horizontal | all
#    render: solid | cutout | translucent
#    full: true | false        collision: true | false
#    shape: cube | slab | stairs | vertical_slab | pane | slope
#    forms: slab, stairs, vertical_slab, pane, slope
#        автоматически создаёт варианты <id>_slab, <id>_stairs и т.д. из одного define!
#        либо со своими id: forms: slab=my_slab, stairs=my_stairs
#    hitbox: "0 0 0 16 8 16; 4 8 4 12 16 12"   (кастомный хитбокс 0..16, поворачивается по facing)
#    dynamic: true             dynamic_click: creative | op | all | none
#        динамический блок-хамелеон: ПКМ с любым блоком в руке копирует его текстуру!
#
#  define item <id>:
#    name: "текст"             stack_size: 1..64
#    rarity: common | uncommon | rare | epic
#    type: item | food | drink | spawn_egg | sword | pickaxe | axe | shovel | hoe
#    use_duration: 32          return_item: "minecraft:glass_bottle"
#    cooldown: 20              heal: 4
#    effects: "speed 20 1, regeneration 5 0"
#    hold: true                use_animation: bow | spyglass | spear | block | drink
# ==========================================================

namespace example

# Один define создаёт сам блок + полублок (ruby_block_slab), ступеньки (ruby_block_stairs)
# и вертикальную плиту (ruby_block_vertical_slab)!
define block ruby_block:
	name: "Рубиновый блок"
	hardness: 5
	resistance: 6
	sound: metal
	light: 7
	requires_tool: true
	facing: horizontal
	render: solid
	full: true
	forms: slab, stairs, vertical_slab

# Блок с отдачей редстоун-сигнала и кастомным хитбоксом пьедестала
define block ruby_core:
	name: "Рубиновое энергоядро"
	hardness: 3
	resistance: 6
	sound: metal
	light: 12
	redstone_power: 15
	full: false
	base_texture: "example:block/ruby_block"
	hitbox: "2 0 2 14 4 14; 4 4 4 12 14 12"

# Динамический блок-хамелеон (куб + ступеньки + полублок): кликни любым блоком для маскировки!
define block chameleon_block:
	name: "Блок-хамелеон"
	hardness: 1.5
	resistance: 6
	sound: glass
	render: cutout
	full: false
	base_texture: "minecraft:block/glass"
	dynamic: true
	dynamic_click: creative
	forms: slab=chameleon_slab, stairs=chameleon_stairs

define item ruby:
	name: "Рубин"
	stack_size: 64
	rarity: rare
	fire_resistant: false

# Напиток с кастомным временем питья, возвратом пустой бутылочки, эффектами и кулдауном
define item ruby_elixir:
	name: "&dРубиновый эликсир"
	lore: "&7Освежающий энергетический напиток\n&7Возвращает пустой пузырёк после питья"
	type: drink
	stack_size: 16
	rarity: rare
	nutrition: 4
	saturation: 0.6
	use_duration: 28
	return_item: "minecraft:glass_bottle"
	cooldown: 60
	heal: 4
	effects: "speed 15 1, regeneration 6 0"

# Отдельное яйцо призыва с настраиваемой двухцветной окраской
define item ruby_golem_egg:
	name: "&cЯйцо призыва железного защитника"
	type: spawn_egg
	spawn_entity: "minecraft:iron_golem"
	egg_colors: "#991B1B #FCA5A5"

on place:
	if "%block%" is "example:ruby_block":
		send "&cРубиновый блок поставлен. Скрипт: %script%" to player

command /ruby:
	permission: 2
	aliases: gems
	give player example:ruby_block 8
	give player example:ruby_block_slab 8
	give player example:ruby_block_stairs 8
	give player example:ruby_core 2
	give player example:chameleon_block 8
	give player example:chameleon_stairs 8
	give player example:ruby 8
	give player example:ruby_elixir 4
	give player example:ruby_golem_egg 1
	send "&cВыдан полный рубиновый набор v1.2.0 (формы, энергоядро, хамелеоны, эликсир и яйцо призыва)!" to player
