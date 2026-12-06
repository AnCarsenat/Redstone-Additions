package ra.modules.interactive

import ra.core.block.particleViewersSel
import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.scoreboard.scoreboard
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.Blocks
import io.github.ayfri.kore.generated.Items
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.block.CustomBlock
import ra.core.block.gogglesHeader
import ra.core.block.placeBlock
import ra.core.block.readProperty
import ra.core.block.setOnNew
import ra.core.define
import ra.core.raw
import ra.core.item.loreItem
import ra.core.block.breakCheck
import ra.core.block.finishPlacement
import ra.core.blockRegisterMessage
import ra.core.executeRun
import ra.core.block.placementGuard
import ra.core.block.dropItem
import ra.core.block.blockOnBreak
import ra.core.block.STONE_BREAK_SOUND
import ra.core.block.Unlock
import ra.core.block.recipeResult
import ra.core.block.shapedRecipe
import ra.core.block.markerSel
import ra.core.block.soundListenersSel
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.features.recipes.types.key

/**
 * Block Breaker: a dispenser that breaks the block in front of it when powered, at most once per
 * `cooldown` ticks (20 by default; the countdown is `ra.cooldown`, shared with ra_lib).
 */
object BlockBreaker {
	val block = CustomBlock(Ns.INTERACTIVE, "block_breaker", "Block Breaker", model = "minecraft:dispenser", dirType = 2)
	val item = block.loreItem {}
	val registerBlock = block.fn("register_block")
	private val fire = block.fn("fire")
	private const val DEFAULT_COOLDOWN = 20

	fun Ra.registerBlockBreaker() {
		block(block)
		// Ticks between two breaks. A server admin's setting, not a player's: a fast breaker is a
		// fast quarry. Read with a default, so a breaker placed before it was seeded acts at 20.
		properties(block) {
			// Players down to 10 ticks (two blocks a second); faster is an admin's.
			number("cooldown", min = 10, max = 1200, adminMin = 1, goggles = false, default = DEFAULT_COOLDOWN)
		}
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
			setOnNew(block, "data.properties.cooldown", "$DEFAULT_COOLDOWN")
			finishPlacement(block, removePlaceTag = false, withinBlock = false)
		}
		pack.define(block.goggles) { gogglesHeader(block, nameY = 1.0) }
		pack.define(fire) { fire() }

		val onBreak = pack.blockOnBreak(block, drop = { dropItem(item) }, sound = STONE_BREAK_SOUND, cloud = true)

		pack.define(block.tick) {
			breakCheck(block, Blocks.DISPENSER, onBreak)

			raw("scoreboard players add ${block.markerSel()} ${Obj.COOLDOWN} 1")

			// One gated call instead of five identical selector sweeps that each re-tested the
			// same conditions -- and re-tested them AFTER the first had already changed the
			// world. See fire, which also waits out the breaker's own cooldown.
			executeRun("as ${block.markerSel()} at @s if block ~ ~ ~ dispenser[triggered=true] unless block ^ ^ ^1 #air", fire)
		}
	}

	/**
	 * Break the block in front. As the marker, at the breaker, already confirmed powered and with
	 * something breakable in front.
	 *
	 * THE COOLDOWN IS RESET FIRST, AND THAT IS THE WHOLE POINT. This used to be five separate
	 * `execute ... unless block ^ ^ ^1 #air ...` lines, with the reset on the last one. The first
	 * line destroys that block -- so by the time the reset line re-tested
	 * `unless block ^ ^ ^1 #air`, the space WAS air, the condition was false, and the reset never
	 * ran. The counter climbed for ever, the `scores={ra.cooldown=20..}` gate was true on every
	 * tick from then on, and the breaker had no cooldown at all.
	 *
	 * Testing a condition once, acting on it, and never re-testing it afterwards is the fix. It is
	 * the same mistake the Clock's latch made in miniature.
	 */
	private fun Function.fire() {
		// The breaker's own period. A powered breaker with nothing in reach keeps counting, so the
		// first block to arrive is broken at once -- as before, when the period was a fixed 20.
		readProperty("cooldown", default = DEFAULT_COOLDOWN, min = 1)
		raw("execute unless score @s ${Obj.COOLDOWN} >= #prop ${Obj.TEMP} run return 0")
		scoreboard.players.set(self(), Obj.COOLDOWN, 0)
		raw("execute positioned ^ ^ ^1 unless block ~ ~ ~ #ra_lib:unbreakable run fill ~ ~ ~ ~ ~ ~ air destroy")
		raw("playsound minecraft:block.stone.break block ${soundListenersSel()} ~ ~ ~ 1 0.8")
		raw("""execute positioned ^ ^ ^1 run particle minecraft:block{block_state:"minecraft:stone"} ~ ~ ~ 0.3 0.3 0.3 0.1 20 normal ${particleViewersSel()}""")
	}
}
