package ra.tools.wrench

import io.github.ayfri.kore.arguments.types.literals.allPlayers
import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.advancement
import io.github.ayfri.kore.commands.data
import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.returnFail
import io.github.ayfri.kore.commands.tag
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.arguments.types.AdvancementArgument
import net.benwoodworth.knbt.NbtByte
import ra.core.Ra
import ra.core.Storage
import ra.core.define
import ra.core.executeReturnRun
import ra.core.executeRun
import ra.core.raw
import ra.core.block.WRENCH_HEAR_TAG
import ra.core.block.noticeReceiversSel
import ra.tools.REACH_4
import ra.tools.ToolItems
import ra.tools.raycast
import ra.tools.tool

/** The Wrench: RMB toggles a block or assembles a multiblock, Shift+RMB cycles a block's settings. */
object Wrench {
	val give = tool("wrench/give")
	val onUse = tool("wrench/on_use")
	val rmbFunction = tool("wrench/rmb_function")
	val shiftRmbFunction = tool("wrench/shift_rmb_function")
	val foundBlock = tool("wrench/found_block")
	private val entityHooks = tool("wrench/entity_hooks")

	/** Multiblock bases answer to either tag: older ones were placed before the custom_block form. */
	private val BASE_TAGS = listOf("ra.multiblock_base", "ra.custom_block.multiblock_base")

	fun Ra.registerWrench() {
		pack.define(give) {
			raw("give @s ${ToolItems.wrench.spec.giveArg()}")
			raw("""tellraw @s [{text:"[RA] ",color:"gold"},{text:"Received ",color:"gray"},{text:"Wrench",color:"gold"}]""")
		}
		pack.define(onUse) { onUse() }
		pack.define(rmbFunction) { rmb() }
		pack.define(shiftRmbFunction) { shiftRmb() }
		pack.define(foundBlock) { foundBlock(this@registerWrench) }
		// Written once every part has added its hooks.
		afterAllParts {
			pack.define(entityHooks) {
				for (hook in wrenchEntityHooks) raw("execute if function ${hook.asId()} run return 1")
				raw("return 0")
			}
		}
	}

	/** As the player, from the `ra:tools/wrench_use` advancement. */
	private fun Function.onUse() {
		advancement { revoke(self(), AdvancementArgument("tools/wrench_use", "ra")) }

		// Mark that player clicked this tick (for tag cleanup in ra:tick).
		tag(self()) { add("ra.wrench_clicked") }

		// If player is already holding (has tag), skip execution.
		raw("execute if entity @s[tag=ra.wrench_active] run return fail")

		// Mark player as actively using this tool.
		tag(self()) { add("ra.wrench_active") }

		executeReturnRun("if predicate ra:is_sneaking", shiftRmbFunction)
		function(rmbFunction)
	}

	/** RMB, not sneaking: toggle wireless blocks, or assemble/toggle multiblocks. As the player. */
	private fun Function.rmb() {
		data(Storage.TEMP) { remove("wrench_found") }
		// A multiblock report goes to this player alone (WrenchMultiblock).
		tag(self()) { add("ra.wrench_user") }
		// A toggle's readout (a Book Printer giving its Schematic back) goes to WRENCH_READOUT too.
		tagReadoutHearers()
		raycast("wrench_found", foundBlock)

		// If no custom block found, try multiblock assembly/interaction at the looked-at block.
		for (step in REACH_4) executeRun(
			"unless data storage ra:temp wrench_found at @s anchored eyes positioned ^ ^ ^$step align xyz positioned ~0.5 ~ ~0.5",
			WrenchMultiblock.tryMultiblock,
		)

		raw("""execute unless data storage ra:temp wrench_found run tellraw @s [{text:"[Wrench] ",color:"gold"},{text:"No custom block or multiblock found nearby.",color:"gray"}]""")
		data(Storage.TEMP) { remove("wrench_found") }
		tag(allPlayers()) { remove("ra.wrench_user") }
		tag(allPlayers()) { remove(WRENCH_HEAR_TAG) }
	}

	/** Shift+RMB: cycle the block in front of the player. As the player. */
	private fun Function.shiftRmb() {
		// An entity the registered hooks handle (a cart upgrade) comes before the blocks behind it.
		raw("execute if function ${entityHooks.asId()} run return 1")
		data(Storage.TEMP) { remove("wrench_found") }
		// The menu and every cycler message this player specifically; the wrench runs `as` the
		// marker from here on and would otherwise have no idea who swung it.
		tag(self()) { add("ra.wrench_user") }
		tagReadoutHearers()
		// The block the crosshair is on.
		raycast("wrench_found", WrenchMenu.cycleBlock)

		raw("""execute unless data storage ra:temp wrench_found run tellraw @s [{text:"[Wrench] ",color:"gold"},{text:"No cyclable block found nearby.",color:"gray"}]""")
		data(Storage.TEMP) { remove("wrench_found") }

		tag(allPlayers()) { remove("ra.wrench_user") }
		tag(allPlayers()) { remove(WRENCH_HEAR_TAG) }
	}

	/**
	 * Tags who hears the cycle's readout ([ra.core.block.WRENCH_READOUT]): this player, and the
	 * players within 10 blocks with chat notices on. As the player; untag every player after.
	 */
	fun Function.tagReadoutHearers() {
		tag(self()) { add(WRENCH_HEAR_TAG) }
		raw("execute at @s run tag ${noticeReceiversSel(10)} add $WRENCH_HEAR_TAG")
	}

	/**
	 * Plain RMB landed on a custom block. As its marker.
	 *
	 * The toggles come from the registry (`ra.wrenchToggles`): each block with a plain-RMB action
	 * registers its tag and function, so this list never names a module. No shipped block registers
	 * one as of v6.0.1 (the Wireless Emitter and Receiver were the last, toggling a hidden `enabled`
	 * property); the registry stays for extensions.
	 */
	private fun Function.foundBlock(ra: Ra) {
		data(Storage.TEMP) { modify("wrench_found", NbtByte(1)) }

		for (route in ra.wrenchToggles) executeRun("if entity @s[tag=${route.tag}]", route.fn)

		// Multiblock bases - try to assemble (an assembled one only says so).
		for (tag in BASE_TAGS) executeRun("if entity @s[tag=$tag] at @s", WrenchMultiblock.handleMultiblockBase)

		// No action for other blocks.
		val none = (ra.wrenchToggles.map { it.tag } + BASE_TAGS).joinToString(" ") { "unless entity @s[tag=$it]" }
		raw("""execute $none run tellraw @a[tag=ra.wrench_active,distance=..8] [{text:"[Wrench] ",color:"gold"},{text:"This block cannot be toggled.",color:"gray"}]""")
	}
}
