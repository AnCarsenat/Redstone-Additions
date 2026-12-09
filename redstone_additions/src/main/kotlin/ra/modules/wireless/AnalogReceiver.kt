package ra.modules.wireless

import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.generated.Blocks
import io.github.ayfri.kore.generated.Items
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.TextFormat
import ra.core.block.BreakTest
import ra.core.block.CustomBlock
import ra.core.block.STONE_BREAK_SOUND
import ra.core.block.Unlock
import ra.core.block.blockGive
import ra.core.block.blockOnBreak
import ra.core.block.blockTick
import ra.core.block.dataLine
import ra.core.block.dropItem
import ra.core.block.finishPlacement
import ra.core.block.gogglesHeader
import ra.core.block.markerSel
import ra.core.block.outputShell
import ra.core.block.placeBlock
import ra.core.block.placementGuard
import ra.core.block.propLine
import ra.core.block.recipeResult
import ra.core.block.setOnNew
import ra.core.block.shapedRecipe
import ra.core.block.targetPowerFill
import ra.core.blockRegisterMessage
import ra.core.define
import ra.core.item.loreItem
import ra.core.raw
import ra.core.text
import ra.modules.wireless.Channel.LEVEL

/**
 * Analog Receiver: outputs its channel's level, 0-15 -- the strongest an Analog Emitter on the
 * channel sends, or 15 while a Wireless Emitter on it is powered. Every target block in the 3x3x3
 * cube gets the level as its `power` (see [targetPowerFill]), and iron blocks there turn into
 * redstone blocks while it is above 0, as on the Signal Calculator.
 *
 * A LOCKED CONTAINER (#229). The block is a barrel, so a comparator reads the level too: it holds
 * [FILL_ITEMS] for each level, sticks that do not stack, so that a comparator gives exactly that
 * level. Players cannot open it (it is locked with a key nobody holds: [LOCK]), and a hopper that
 * could reach its contents is broken off where it stands, every tick: one under it, one above it
 * pointing down, one beside it pointing in. (A hopper minecart under it is not caught; the next
 * resync puts the right items back.) Its contents never drop: a broken receiver removes them.
 *
 * NOTHING RUNS WHILE THE CHANNEL IS STILL. The emitters push a new level ([Channel.push]) on the
 * tick it changes. A receiver works its level out itself ([resync]) only when it is placed and
 * once every [RESYNC] ticks, which picks up a channel edited in the Data Handler, a target block
 * placed next to it since, and an emitter that vanished without breaking (a /kill).
 */
object AnalogReceiver {
	const val PHYSICAL = "minecraft:barrel"
	val block = CustomBlock(Ns.WIRELESS, "analog_receiver", "Analog Receiver", model = "minecraft:amethyst_block", physical = PHYSICAL)
	val item = block.loreItem {}

	const val RESYNC = 40

	/** The output matches the channel. Cleared on every receiver each [RESYNC] ticks. */
	private const val SYNCED = "ra.wl.synced"

	private val resync = block.fn("resync")
	private val apply = block.fn("apply")
	private val output = block.fn("output")
	private val guard = block.fn("guard")
	private val fill = block.fn("fill")
	private val dropContents = block.fn("drop_contents")
	val lock = block.fn("lock")

	/** The barrel's key: no item in the game carries it. */
	const val LOCK = """{items:"minecraft:barrier",components:{"minecraft:custom_data":{ra:{analog_receiver_key:1b}}}}"""

	/** One filler: a stick that does not stack, marked so a broken receiver's fillers can be found. */
	private const val FILLER = """id:"minecraft:stick",count:1,components:{"minecraft:max_stack_size":1,"minecraft:custom_data":{ra:{analog_receiver_fill:1b}},"minecraft:item_name":"Analog Receiver level"}"""

	/**
	 * Fillers for level [s] in a 27-slot barrel of one-item stacks: a comparator gives
	 * floor(1 + 14 * n / 27) for n of 1 or more, so the fewest that reach s are
	 * ceil(27 * (s - 1) / 14), and at least one; none for 0.
	 */
	fun fillItems(s: Int) = if (s <= 0) 0 else maxOf(1, (27 * (s - 1) + 13) / 14)

	/** Hoppers that could take from it: under it (any), above it facing down, beside it facing in. */
	private val HOPPER_SPOTS = listOf(
		"~ ~-1 ~" to "minecraft:hopper", "~ ~1 ~" to "minecraft:hopper[facing=down]",
		"~ ~ ~-1" to "minecraft:hopper[facing=south]", "~ ~ ~1" to "minecraft:hopper[facing=north]",
		"~-1 ~ ~" to "minecraft:hopper[facing=east]", "~1 ~ ~" to "minecraft:hopper[facing=west]",
	)

	private const val T = Obj.TEMP

	fun Ra.registerAnalogReceiver() {
		block(block)
		properties(block) {
			// Compared as a value, never pasted into a command.
			text("channel", TextFormat.NAME)
		}
		pack.blockRegisterMessage(block)
		pack.blockGive(block)
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.COMPARATOR)) {
			pattern(" L ", "CAC", "SSS")
			key("L", Items.LIGHTNING_ROD)
			key("C", Items.COMPARATOR)
			key("A", Items.AMETHYST_SHARD)
			key("S", Items.SMOOTH_STONE_SLAB)
		}

		// As bat, at bat position. The first tick's resync gives it its level.
		pack.define(block.handlePlacement) {
			placementGuard(block, checkExisting = false)
			placeBlock(block)
			raw("function ${lock.asId()}")
			setOnNew(block, "data.properties.channel", "\"default\"")
			setOnNew(block, "data.status.level", "0")
			finishPlacement(block)
		}

		// From scratch: the strongest level on our channel. As the marker, at it.
		pack.define(resync) {
			defaultChannel()
			raw("data modify storage ra:temp wl_channel set from entity @s data.properties.channel")
			raw("scoreboard players set #wl.other $T 0")
			raw("function ${Channel.collect.asId()}")
			raw("scoreboard players operation #wl.level $T = #wl.other $T")
			raw("function ${apply.asId()}")
			raw("tag @s add $SYNCED")
		}

		// From an emitter: as the marker, at it, the channel already matched.
		pack.define(Channel.push) {
			raw("execute if score @s $LEVEL = #wl.level $T run return 0")
			raw("function ${apply.asId()}")
		}

		// Show #wl.level. As the marker, at it.
		pack.define(apply) {
			raw("scoreboard players operation @s $LEVEL = #wl.level $T")
			raw("execute store result entity @s data.status.level int 1 run scoreboard players get @s $LEVEL")
			raw("execute store result storage ra:temp wl_out.level int 1 run scoreboard players get @s $LEVEL")
			raw("function ${output.asId()} with storage ra:temp wl_out")
			raw("function ${fill.asId()}")
			raw("execute if score @s $LEVEL matches 1.. run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 redstone_block replace iron_block")
			raw("execute if score @s $LEVEL matches ..0 run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 iron_block replace redstone_block")
		}

		// At the block: locked, so the barrel cannot be opened.
		pack.define(lock) { raw("data modify block ~ ~ ~ lock set value $LOCK") }

		// As the marker, at it: the barrel holds the fillers for its level, and nothing else.
		pack.define(fill) {
			for (s in 0..15) {
				val items = (0 until fillItems(s)).joinToString(",", "[", "]") { "{Slot:${it}b,$FILLER}" }
				raw("execute if score @s $LEVEL matches $s run return run data modify block ~ ~ ~ Items set value $items")
			}
		}

		// As the marker, at it: break off any hopper that could reach the contents (drops the hopper and what it holds).
		pack.define(guard) {
			for ((at, b) in HOPPER_SPOTS) raw("execute if block $at $b run setblock $at minecraft:air destroy")
		}

		// At a broken receiver: the fillers the barrel dropped go.
		pack.define(dropContents) {
			raw("execute as @e[type=minecraft:item,distance=..3] if items entity @s contents minecraft:stick[minecraft:custom_data~{ra:{analog_receiver_fill:1b}}] run kill @s")
		}

		// Macro {level}: only ever the integer [apply] stored from a score.
		pack.define(output) { raw("\$" + targetPowerFill(1, "\$(level)")) }

		pack.define(block.goggles) {
			gogglesHeader(block, nameY = 1.0)
			propLine("channel", "Channel: ", "aqua", y = 0.8)
			dataLine("level", "Output: ", "red", y = 0.6)
		}

		// A broken receiver puts its outputs out, or whatever it touched stays powered.
		val onBreak = pack.blockOnBreak(
			block, drop = { dropItem(item) }, sound = STONE_BREAK_SOUND, cloud = true,
			afterVanillaKill = {
				raw("function ${dropContents.asId()}")
				outputShell(on = false)
				raw(targetPowerFill(1, "0"))
			},
		)
		pack.blockTick(block, onBreak, BreakTest.NotBlock(Blocks.BARREL)) {
			raw("execute as ${block.markerSel()} at @s run function ${guard.asId()}")
			// One counter for every receiver, as the Signal Calculator does.
			raw("scoreboard players add #wl.resync $T 1")
			raw("execute if score #wl.resync $T matches $RESYNC.. run tag ${block.markerSel()} remove $SYNCED")
			raw("execute if score #wl.resync $T matches $RESYNC.. run scoreboard players set #wl.resync $T 0")
			raw("execute as ${block.markerSel("tag=!$SYNCED")} at @s run function ${resync.asId()}")
		}
	}
}
