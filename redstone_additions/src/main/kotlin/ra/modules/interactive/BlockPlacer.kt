package ra.modules.interactive

import io.github.ayfri.kore.generated.Blocks
import io.github.ayfri.kore.features.rawResource
import io.github.ayfri.kore.functions.Function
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
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.features.recipes.types.key

/**
 * Block Placer: a dispenser that places the blocks it holds, the vanilla way, once per redstone
 * pulse.
 *
 * HOW. Since 26.4 an item can carry `minecraft:dispense_behavior`, which a dispenser uses instead
 * of the item's default. The placer's tick gives every stack inside it [BEHAVIOR], a lone
 * `place_block`, and the dispenser itself does the rest when it fires: the block takes its state
 * from the dispenser's facing (stairs, logs, pistons...), keeps its data (a shulker box keeps its
 * contents, a banner its pattern, a head its skin), plays its own sound, and one item is used. An
 * item that is no block fails `place_block` and stays where it is.
 *
 * Up to 6.0.5 the placer ran `setblock <id>` itself every `cooldown` ticks while powered: default
 * states only, and every component lost, so a full shulker box was placed empty.
 *
 * THE TAG LEAVES WITH THE ITEM, so it is taken off again wherever the pack can see it go:
 * - a player's inventory ([STRIP_ADVANCEMENT], `inventory_changed`), whichever way it got there;
 * - the contents the dispenser drops when the placer breaks ([onBreak]);
 * - every placer's contents on uninstall ([stripContents], from ra:uninstall/confirm).
 * A hopper, Item Pipe or Item Mover pulling from a placer is the way out the pack does not see: the stack keeps the tag
 * (it stacks only with tagged stacks, and an ordinary dispenser places it) until a player picks it
 * up.
 */
object BlockPlacer {
	val block = CustomBlock(Ns.INTERACTIVE, "block_placer", "Block Placer", model = "minecraft:dispenser", dirType = 2)
	val item = block.loreItem {}
	val registerBlock = block.fn("register_block")
	private val tagContents = block.fn("tag_contents")
	/** As any entity, at a placer: takes the tag off every stack in it. */
	val stripContents = block.fn("strip_contents")
	private val stripPlayer = block.fn("strip_player")

	/** The `minecraft:dispense_behavior` every stack in a placer carries, as SNBT. */
	private const val BEHAVIOR = """[{type:"minecraft:place_block"}]"""
	private const val BEHAVIOR_JSON = """[{"type": "minecraft:place_block"}]"""
	/** An item predicate matching a stack that carries [BEHAVIOR]. */
	private const val TAGGED = "*[minecraft:dispense_behavior=$BEHAVIOR]"
	private const val UNTAGGED = "*[!minecraft:dispense_behavior]"

	private val TAG_MODIFIER = "${Ns.INTERACTIVE.id}:block_placer/tag"
	private val STRIP_MODIFIER = "${Ns.INTERACTIVE.id}:block_placer/strip"
	private const val STRIP_ADVANCEMENT_PATH = "block_placer/strip"
	private val STRIP_ADVANCEMENT = "${Ns.INTERACTIVE.id}:$STRIP_ADVANCEMENT_PATH"

	/** The slots of a player a placed-from stack can land in. */
	private val PLAYER_SLOTS = (0..35).map { "container.$it" } + listOf("weapon.offhand", "armor.head")

	fun Ra.registerBlockPlacer() {
		block(block)
		pack.blockRegisterMessage(block)
		pack.specGive(block, item)
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.PISTON), count = null) {
			pattern("CCC", "CPC", "CRC")
			key("C", listOf(Items.COBBLESTONE, Items.BLACKSTONE, Items.COBBLED_DEEPSLATE))
			key("P", listOf(Items.PISTON))
			key("R", listOf(Items.REDSTONE))
		}

		// Kore 2.29 has no builder for 26.4's dispense_behavior: the three files are written raw.
		pack.rawResource("item_modifier", "block_placer/tag", Ns.INTERACTIVE.id) {
			"""{"type": "minecraft:set_components", "components": {"minecraft:dispense_behavior": $BEHAVIOR_JSON}}"""
		}
		pack.rawResource("item_modifier", "block_placer/strip", Ns.INTERACTIVE.id) {
			"""{"type": "minecraft:set_components", "components": {"!minecraft:dispense_behavior": {}}}"""
		}
		pack.rawResource("advancement", STRIP_ADVANCEMENT_PATH, Ns.INTERACTIVE.id) {
			"""{
				"criteria": {"tagged": {"trigger": "minecraft:inventory_changed", "conditions": {
					"items": [{"components": {"minecraft:dispense_behavior": $BEHAVIOR_JSON}}]
				}}},
				"rewards": {"function": "${stripPlayer.asId()}"}
			}"""
		}

		pack.define(block.handlePlacement) {
			placementGuard(block, checkExisting = false)
			placeBlock(block)
			finishPlacement(block, removePlaceTag = false, withinBlock = false)
		}
		pack.define(block.goggles) { gogglesHeader(block, nameY = 1.0) }
		pack.define(tagContents) { tagContents() }
		pack.define(stripContents) {
			for (slot in 0..8) raw("execute if items block ~ ~ ~ container.$slot $TAGGED run item modify block ~ ~ ~ container.$slot $STRIP_MODIFIER")
		}
		pack.define(stripPlayer) {
			raw("advancement revoke @s only $STRIP_ADVANCEMENT")
			for (slot in PLAYER_SLOTS) raw("execute if items entity @s $slot $TAGGED run item modify entity @s $slot $STRIP_MODIFIER")
		}

		// The dispenser drops its contents when it breaks: they leave without the tag.
		val onBreak = pack.blockOnBreak(
			block, drop = { dropItem(item) }, sound = STONE_BREAK_SOUND, cloud = true,
			cleanup = {
				raw("execute as @e[type=minecraft:item,distance=..1.5] if items entity @s contents $TAGGED run item modify entity @s contents $STRIP_MODIFIER")
			},
		)

		// One pass: tagging a placer's own contents reads nothing a neighbour's break changes.
		pack.blockTick(block, onBreak, BreakTest.NotBlock(Blocks.DISPENSER), tagContents)
	}

	/**
	 * As the marker, at the placer: gives [BEHAVIOR] to every stack in it that has no dispense
	 * behavior yet. One test for the whole inventory first, so a stocked placer costs one command
	 * a tick. A stack with a dispense behavior of its own (another pack's) is left as it is.
	 */
	private fun Function.tagContents() {
		raw("execute unless items block ~ ~ ~ container.* $UNTAGGED run return 0")
		for (slot in 0..8) raw("execute if items block ~ ~ ~ container.$slot $UNTAGGED run item modify block ~ ~ ~ container.$slot $TAG_MODIFIER")
	}
}
