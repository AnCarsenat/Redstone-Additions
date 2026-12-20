package ra.modules.interactive

import ra.core.block.particleViewersSel
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.Blocks
import io.github.ayfri.kore.generated.Items
import ra.core.Ns
import ra.core.Ra
import ra.core.block.CustomBlock
import ra.core.block.gogglesHeader
import ra.core.block.placeBlock
import ra.core.define
import ra.core.raw
import ra.core.item.loreItem
import ra.core.block.finishPlacement
import ra.core.blockRegisterMessage
import ra.core.block.placementGuard
import ra.core.block.dropItem
import ra.core.block.blockOnBreak
import ra.core.block.blockTick
import ra.core.block.BreakTest
import ra.core.block.STONE_BREAK_SOUND
import ra.core.block.Unlock
import ra.core.block.recipeResult
import ra.core.block.shapedRecipe
import ra.core.block.soundListenersSel
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.features.recipes.types.key

/**
 * Block Breaker: a dispenser that breaks the block in front of it once per redstone pulse, on the
 * rising edge, like the Block Placer places (and like any dispenser fires). A clock gives repeated
 * breaks.
 *
 * THE EDGE. [POWERED] on the marker remembers that the dispenser was `triggered` last tick: the
 * breaker fires when it is triggered without the tag, and the tag goes when the power does. Up to
 * 6.0.5 it broke every `cooldown` ticks for as long as it was powered.
 */
object BlockBreaker {
	val block = CustomBlock(Ns.INTERACTIVE, "block_breaker", "Block Breaker", model = "minecraft:dispenser", dirType = 2)
	val item = block.loreItem {}
	val registerBlock = block.fn("register_block")
	private val process = block.fn("process")
	private val fire = block.fn("fire")

	/** On a breaker's marker while its dispenser is powered. */
	const val POWERED = "ra.was_powered"

	fun Ra.registerBlockBreaker() {
		block(block)
		pack.blockRegisterMessage(block)
		pack.specGive(block, item)
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.IRON_PICKAXE), count = null) {
			pattern("CCC", "CPC", "CRC")
			key("C", listOf(Items.COBBLESTONE, Items.BLACKSTONE, Items.COBBLED_DEEPSLATE))
			key("P", listOf(Items.IRON_PICKAXE))
			key("R", listOf(Items.REDSTONE))
		}

		pack.define(block.handlePlacement) {
			placementGuard(block, checkExisting = false)
			placeBlock(block)
			finishPlacement(block, removePlaceTag = false, withinBlock = false)
		}
		pack.define(block.goggles) { gogglesHeader(block, nameY = 1.0) }
		pack.define(fire) { fire() }
		pack.define(process) {
			// Falling edge first: an unpowered breaker forgets it was powered.
			raw("execute if entity @s[tag=$POWERED] if block ~ ~ ~ minecraft:dispenser[triggered=false] run tag @s remove $POWERED")
			raw("execute unless entity @s[tag=$POWERED] if block ~ ~ ~ minecraft:dispenser[triggered=true] run function ${fire.asId()}")
		}

		val onBreak = pack.blockOnBreak(block, drop = { dropItem(item) }, sound = STONE_BREAK_SOUND, cloud = true)

		// One pass: a breaker reads only its own dispenser and the block in front.
		pack.blockTick(block, onBreak, BreakTest.NotBlock(Blocks.DISPENSER), process)
	}

	/**
	 * Rising edge: as the marker, at the breaker. The edge is recorded before anything else, so a
	 * pulse with nothing breakable in front is used up too: a block arriving later while the power
	 * is still on waits for the next pulse.
	 */
	private fun Function.fire() {
		raw("tag @s add $POWERED")
		raw("execute positioned ^ ^ ^1 if block ~ ~ ~ #minecraft:air run return 0")
		raw("execute positioned ^ ^ ^1 if block ~ ~ ~ #ra_lib:unbreakable run return 0")
		raw("execute positioned ^ ^ ^1 run fill ~ ~ ~ ~ ~ ~ air destroy")
		raw("playsound minecraft:block.stone.break block ${soundListenersSel()} ~ ~ ~ 1 0.8")
		raw("""execute positioned ^ ^ ^1 run particle minecraft:block{block_state:"minecraft:stone"} ~ ~ ~ 0.3 0.3 0.3 0.1 20 normal ${particleViewersSel()}""")
	}
}
