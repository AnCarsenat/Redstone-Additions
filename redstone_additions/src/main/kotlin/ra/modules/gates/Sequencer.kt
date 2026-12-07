package ra.modules.gates

import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.data
import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.returnRun
import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.Blocks
import io.github.ayfri.kore.generated.Items
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.Tag
import ra.core.WrenchCycle
import ra.core.block.BreakTest
import ra.core.block.CustomBlock
import ra.core.block.Unlock
import ra.core.block.WRENCH_READOUT
import ra.core.block.blockOnBreak
import ra.core.block.blockTick
import ra.core.block.dataLine
import ra.core.block.dropItem
import ra.core.block.finishPlacement
import ra.core.block.forEachMarker
import ra.core.block.gogglesHeader
import ra.core.block.markerSel
import ra.core.block.newMarkerSel
import ra.core.block.placeBlock
import ra.core.block.placementGuard
import ra.core.block.propLine
import ra.core.block.readProperty
import ra.core.block.recipeResult
import ra.core.block.shapedRecipe
import ra.core.block.soundListenersSel
import ra.core.block.targetPowerFill
import ra.core.blockRegisterMessage
import ra.core.define
import ra.core.item.loreItem
import ra.core.item.loreLine
import ra.core.raw
import ra.lib.redstone.Side
import ra.lib.redstone.SideReaders

/**
 * Sequencer: a chaser. Each input pulse lights the next block of the iron track in front of it.
 *
 * - Facing: placed like a dispenser (dir_type 3: the marker carries the facing and a rotation, so
 *   `^ ^ ^k` is the k-th block in front; the smooth quartz block itself has no facing).
 * - Track: the straight run of iron blocks (and the one redstone block it lit) leaving the front, at
 *   most [MAX_STEPS]. Step k turns the k-th track block into a redstone block and the previous lit
 *   one back to iron: the pack's sensor output convention, one position per step. The track length
 *   is the step count; with no track at all, the `steps` property counts instead (Wrench), so a
 *   Sequencer used only for its analog output keeps working.
 * - Input: a rising edge on the back, the two sides or the bottom adds one to the step (1 .. steps,
 *   then back to 1). Facing down or up, the bottom is the track or the reset: only the four sides step.
 * - Reset: a rising edge on the TOP (the bottom when facing up) sets the step to 0, nothing lit;
 *   while it stays on, the input is ignored.
 * - Second output: the step number as an analog level on every target block in the 3x3x3 cube
 *   ([analogShell]), for a single wire carrying the whole state.
 *
 * COST. Idle: the side reads every gate pays (four inputs + the reset), plus [output] on every
 * Sequencer once every [RESYNC] ticks (a target block placed into the cube, a track lengthened or a
 * lit block edited by hand is picked up). An edge: one track scan (at most 15 block tests) and two
 * setblocks.
 *
 * Sequencers placed in 6.0.3 had no facing; the 6.0.3 -> 6.0.4 migration gives them one
 * (ra/migrations/Step6_0_3To6_0_4.kt).
 */
object Sequencer {
	val block = CustomBlock(Ns.GATES, "sequencer", "Sequencer", model = "minecraft:smooth_quartz", dirType = 3)
	val item = block.loreItem {
		lore(
			loreLine("Each pulse lights the next iron block", "gray"),
			loreLine("of the line in front of it", "gray"),
			loreLine("Top: reset", "dark_gray"),
		)
	}
	val process = block.fn("process")
	private val readInput = block.fn("read_input")
	private val readReset = block.fn("read_reset")
	private val advance = block.fn("advance")
	private val reset = block.fn("reset")
	val output = block.fn("output")
	private val write = block.fn("write")
	private val trackLength = block.fn("track_length")
	private val light = block.fn("light")
	private val unlight = block.fn("unlight")
	val cycleSteps = block.fn("cycle_steps")

	const val MAX_STEPS = 15
	private const val DEFAULT_STEPS = 4

	/** The reset side is powered this tick / was last tick. */
	private const val RESET_IN = "ra.sequencer.reset_in"
	private const val RESET_WAS = "ra.sequencer.reset_was"

	private const val RESYNC = 40

	private const val T = Obj.TEMP
	private const val N = "#seq.n"
	private const val S = "#seq.s"
	private const val L = "#seq.l"
	private const val TRACK = "#seq.t"
	private const val NEW = "#seq.new"

	/** World sides that are an input, with the ra.facing values that exclude them (the front; the bottom is the reset when facing up). */
	private val INPUT_SIDES = listOf(Side.NORTH to "2", Side.SOUTH to "3", Side.WEST to "4", Side.EAST to "5", Side.DOWN to "0..1")

	fun Ra.registerSequencer() {
		block(block)
		properties(block) {
			// Used only when there is no track. 15 is technical: the step is put out as a redstone level.
			number("steps", min = 1, max = MAX_STEPS, adminMax = MAX_STEPS, default = DEFAULT_STEPS)
			number("step", min = 0, max = MAX_STEPS, readonly = true, default = 0)
		}
		wrenchCycle(block.id, WrenchCycle("Steps", "steps", cycleSteps))
		pack.define(block.give) { raw("give @s ${item.giveArg()}") }
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.COMPARATOR)) {
			pattern("RCR", "SSS")
			key("R", Items.REPEATER)
			key("C", Items.COMPARATOR)
			key("S", Items.STONE)
		}
		pack.blockRegisterMessage(block)
		pack.define(block.handlePlacement) { handlePlacement() }
		pack.define(process) { process() }
		pack.define(readInput) {
			for ((s, front) in INPUT_SIDES)
				raw("execute unless score @s ${Obj.FACING} matches $front if function ${readSide(s).asId()} run return 1")
			raw("return 0")
		}
		for (s in Side.entries) pack.define(readSide(s)) { returnRun { function(SideReaders.anySide, s.args()) } }
		pack.define(readReset) {
			raw("execute if score @s ${Obj.FACING} matches 1 run return run function ${readSide(Side.DOWN).asId()}")
			raw("return run function ${readSide(Side.UP).asId()}")
		}
		pack.define(trackLength) {
			// Iron blocks, and the redstone block this Sequencer lit (#seq.l): a redstone block placed by
			// hand ends the track, since it could never be put out.
			for (k in 1..MAX_STEPS) {
				raw("execute positioned ^ ^ ^$k unless block ~ ~ ~ minecraft:iron_block unless score $L $T matches $k run return ${k - 1}")
				raw("execute if score $L $T matches $k positioned ^ ^ ^$k unless block ~ ~ ~ minecraft:iron_block unless block ~ ~ ~ minecraft:redstone_block run return ${k - 1}")
			}
			raw("return $MAX_STEPS")
		}
		// Macros {lit}, run with entity @s data.status: only ever an integer 1-15 stored from a score.
		pack.define(light) { raw("\$execute positioned ^ ^ ^\$(lit) if block ~ ~ ~ minecraft:iron_block run setblock ~ ~ ~ minecraft:redstone_block") }
		pack.define(unlight) { raw("\$execute positioned ^ ^ ^\$(lit) if block ~ ~ ~ minecraft:redstone_block run setblock ~ ~ ~ minecraft:iron_block") }
		pack.define(advance) { advance() }
		pack.define(reset) {
			data(self()) { modify("data.properties.step") { set(0) } }
			function(output)
		}
		pack.define(output) {
			measure()
			function(write)
		}
		pack.define(write) { write() }
		pack.define(cycleSteps) { cycleSteps() }
		pack.define(block.goggles) {
			gogglesHeader(block, nameY = 1.0)
			propLine("step", "Step: ", "aqua", y = 0.8)
			dataLine("steps", "Steps: ", "aqua", y = 0.6)
			dataLine("facing", "Facing: ", "gray", y = 0.4)
		}
		val onBreak = pack.blockOnBreak(
			block,
			drop = { dropItem(item) },
			sound = "minecraft:block.stone.break",
			cloud = true,
			cleanup = { raw("execute if data entity @s data.status.lit unless data entity @s data.status{lit:0} run function ${unlight.asId()} with entity @s data.status") },
			afterVanillaKill = { raw(targetPowerFill(1, "0")) },
		)
		pack.blockTick(block, onBreak, BreakTest.NotBlock(Blocks.SMOOTH_QUARTZ)) {
			raw("scoreboard players add #seq.resync $T 1")
			raw("execute if score #seq.resync $T matches $RESYNC.. as ${block.markerSel()} at @s run function ${output.asId()}")
			raw("execute if score #seq.resync $T matches $RESYNC.. run scoreboard players set #seq.resync $T 0")
			forEachMarker(block, process)
		}
	}

	private fun readSide(s: Side) = block.fn("read_${s.id}")

	private fun Function.handlePlacement() {
		placementGuard(block, checkExisting = false)
		placeBlock(block)
		val m = block.newMarkerSel()
		raw("data modify entity $m data.properties set value {steps:$DEFAULT_STEPS,step:0}")
		// ra_lib:placement/place leaves the facing it resolved in ra:temp facing_name.
		raw("data modify entity $m data.status.facing set from storage ra:temp facing_name")
		raw("execute as $m at @s run function ${output.asId()}")
		finishPlacement(block)
	}

	/** As the marker, at its position. Only edges write anything. */
	private fun Function.process() {
		val p = Tag.POWERED
		raw("tag @s add $IGNORE_BLOCKS")
		raw("tag @s remove $p")
		raw("execute if function ${readInput.asId()} run tag @s add $p")
		raw("tag @s remove $RESET_IN")
		raw("execute if function ${readReset.asId()} run tag @s add $RESET_IN")
		raw("tag @s remove $IGNORE_BLOCKS")

		raw("execute if entity @s[tag=$RESET_IN,tag=!$RESET_WAS] run function ${reset.asId()}")
		raw("execute if entity @s[tag=$p,tag=!$WAS_POWERED,tag=!$RESET_IN] run function ${advance.asId()}")

		raw("tag @s[tag=$RESET_IN] add $RESET_WAS")
		raw("tag @s[tag=!$RESET_IN] remove $RESET_WAS")
		raw("tag @s[tag=$p] add $WAS_POWERED")
		raw("tag @s[tag=!$p] remove $WAS_POWERED")
	}

	/** `#seq.s` = the steps property, 1-15. */
	private fun Function.readStepsProperty() {
		readProperty("steps", default = DEFAULT_STEPS, min = 1)
		raw("scoreboard players operation $S $T = #prop $T")
		raw("execute if score $S $T matches ${MAX_STEPS + 1}.. run scoreboard players set $S $T $MAX_STEPS")
	}

	/**
	 * `#seq.t` = the track length (0-15), `#seq.s` = the step count: the track, or the steps
	 * property when there is no track. Also data.status.steps, for the Goggles. As the marker, at it.
	 */
	private fun Function.measure() {
		raw("scoreboard players set $L $T 0")
		raw("execute store result score $L $T run data get entity @s data.status.lit")
		raw("execute store result score $TRACK $T run function ${trackLength.asId()}")
		readStepsProperty()
		raw("execute if score $TRACK $T matches 1.. run scoreboard players operation $S $T = $TRACK $T")
		raw("execute store result entity @s data.status.steps int 1 run scoreboard players get $S $T")
	}

	/** One rising edge: the next step, wrapping after the last. As the marker, at it. */
	private fun Function.advance() {
		measure()
		raw("execute store result score $N $T run data get entity @s data.properties.step")
		raw("scoreboard players add $N $T 1")
		raw("execute if score $N $T > $S $T run scoreboard players set $N $T 1")
		raw("execute store result entity @s data.properties.step int 1 run scoreboard players get $N $T")
		function(write)
	}

	/**
	 * Write data.properties.step to the outputs, after [measure]. As the marker, at it.
	 *
	 * The lit track position is kept in data.status.lit, so the block lit last is put out even when
	 * the step changed some other way (reset, Data Handler, a shorter track).
	 */
	private fun Function.write() {
		raw("execute store result score $N $T run data get entity @s data.properties.step")
		raw("execute if score $N $T matches ${MAX_STEPS + 1}.. run scoreboard players set $N $T $MAX_STEPS")
		raw("execute if score $N $T matches ..-1 run scoreboard players set $N $T 0")
		analogShell(N)

		// The position to light: the step, when the track reaches it.
		raw("scoreboard players set $NEW $T 0")
		raw("execute if score $N $T matches 1.. if score $N $T <= $TRACK $T run scoreboard players operation $NEW $T = $N $T")
		raw("execute if score $L $T matches 1.. unless score $L $T = $NEW $T run function ${unlight.asId()} with entity @s data.status")
		raw("execute store result entity @s data.status.lit int 1 run scoreboard players get $NEW $T")
		raw("execute if score $NEW $T matches 1.. run function ${light.asId()} with entity @s data.status")
	}

	/** Wrench: steps + 1, 15 wraps to 2. As the marker, at it. */
	private fun Function.cycleSteps() {
		readStepsProperty()
		raw("scoreboard players add $S $T 1")
		raw("execute if score $S $T matches ${MAX_STEPS + 1}.. run scoreboard players set $S $T 2")
		raw("execute store result entity @s data.properties.steps int 1 run scoreboard players get $S $T")
		raw("scoreboard players operation #seq.w $T = $S $T")
		// A step past the new last one starts again from 1.
		raw("execute store result score $N $T run data get entity @s data.properties.step")
		raw("execute if score $N $T > $S $T run data modify entity @s data.properties.step set value 1")
		function(output)
		val head = """{text:"[Wrench] ",color:"gold"},{text:"${block.name}: ",color:"gray"},{score:{name:"#seq.w",objective:"$T"},color:"aqua"},{text:" steps",color:"aqua"}"""
		raw("""execute if score $TRACK $T matches 0 run tellraw $WRENCH_READOUT [$head,{text:" (no track)",color:"gray"}]""")
		raw("""execute if score $TRACK $T matches 1.. run tellraw $WRENCH_READOUT [$head,{text:" when it has no track; its track sets ",color:"gray"},{score:{name:"$TRACK",objective:"$T"},color:"aqua"}]""")
		raw("playsound minecraft:block.lever.click block ${soundListenersSel(10)} ~ ~ ~ 0.6 1.4")
	}
}
