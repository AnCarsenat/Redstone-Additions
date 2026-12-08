package ra.modules.gates

import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.returnRun
import io.github.ayfri.kore.functions.Function
import ra.core.Obj
import ra.core.Ra
import ra.core.Tag
import ra.core.block.CustomBlock
import ra.core.define
import ra.core.raw
import ra.lib.redstone.Side
import ra.lib.redstone.SideReaders

/**
 * The input side of the facing blocks that step once per pulse: the Sequencer and the Note
 * Sequencer (`ra_audio`). Their front is their output (a track), so it is never read.
 *
 * - Step: a rising edge on the back, either side or the bottom.
 * - Reset: a rising edge on the top (the bottom, for a block facing up). While it stays on, the
 *   step input is ignored.
 *
 * Read as the marker, which carries `ra.facing` (0 down, 1 up, 2 north, 3 south, 4 west, 5 east).
 */
internal object FacingStepper {
	/** The reset side is powered this tick / was last tick. */
	private const val RESET_IN = "ra.sequencer.reset_in"
	private const val RESET_WAS = "ra.sequencer.reset_was"

	/** World sides that step, with the ra.facing values that exclude them (the front; the bottom is the reset when facing up). */
	private val INPUT_SIDES = listOf(Side.NORTH to "2", Side.SOUTH to "3", Side.WEST to "4", Side.EAST to "5", Side.DOWN to "0..1")

	private fun readSide(block: CustomBlock, s: Side) = block.fn("read_${s.id}")
	private fun readInput(block: CustomBlock) = block.fn("read_input")
	private fun readReset(block: CustomBlock) = block.fn("read_reset")

	/** Defines `blocks/<id>/read_input`, `read_reset` and the side readers they use. */
	fun Ra.defineStepInputs(block: CustomBlock) {
		pack.define(readInput(block)) {
			for ((s, front) in INPUT_SIDES)
				raw("execute unless score @s ${Obj.FACING} matches $front if function ${readSide(block, s).asId()} run return 1")
			raw("return 0")
		}
		for (s in Side.entries) pack.define(readSide(block, s)) { returnRun { function(SideReaders.anySide, s.args()) } }
		pack.define(readReset(block)) {
			raw("execute if score @s ${Obj.FACING} matches 1 run return run function ${readSide(block, Side.DOWN).asId()}")
			raw("return run function ${readSide(block, Side.UP).asId()}")
		}
	}

	/** The per-tick body, as the marker at it: [reset] on a reset edge, [advance] on a step edge. */
	fun Function.stepOnEdges(block: CustomBlock, reset: String, advance: String) {
		val p = Tag.POWERED
		raw("tag @s add $IGNORE_BLOCKS")
		raw("tag @s remove $p")
		raw("execute if function ${readInput(block).asId()} run tag @s add $p")
		raw("tag @s remove $RESET_IN")
		raw("execute if function ${readReset(block).asId()} run tag @s add $RESET_IN")
		raw("tag @s remove $IGNORE_BLOCKS")

		raw("execute if entity @s[tag=$RESET_IN,tag=!$RESET_WAS] run function $reset")
		raw("execute if entity @s[tag=$p,tag=!$WAS_POWERED,tag=!$RESET_IN] run function $advance")

		raw("tag @s[tag=$RESET_IN] add $RESET_WAS")
		raw("tag @s[tag=!$RESET_IN] remove $RESET_WAS")
		raw("tag @s[tag=$p] add $WAS_POWERED")
		raw("tag @s[tag=!$p] remove $WAS_POWERED")
	}
}
