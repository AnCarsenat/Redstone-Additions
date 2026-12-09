package ra.modules.signal

import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.generated.Items
import ra.core.GameplayModule
import ra.core.GiveBundle
import ra.core.Ns
import ra.core.Ra
import ra.core.TagRoute
import ra.core.define
import ra.core.moduleLoaded
import ra.modules.wires.WiresBlocks
import ra.modules.wires.WiresBlocks.Criterion
import ra.modules.wires.WiresBlocks.WiresItem
import ra.modules.wires.WiresBlocks.WiresRecipe
import ra.modules.wires.WiresBlocks.recipe
import ra.modules.wires.WiresBlocks.stackNbt
import ra.modules.wires.blocks.extraSpecs
import ra.modules.wires.common.Common

/**
 * Signal Networks (`ra_signal`, #47): the Signal Cable, Writer and Reader ([SignalNetwork]).
 *
 * UNRELEASED. Kept in the source but not in the pack: [ra.RedstoneAdditions] adds this module only
 * when the build is run with `-Pra.unreleased`, so the default build, DevWorld deploys and the
 * Modrinth release leave it out. Its user docs wait in `planning/design/signal-networks.md`.
 *
 * The blocks are placed, linked and broken by the Transport Networks machinery (the shared Wires
 * placement, the `signal` class of `ra_lib:transport`), so their items keep the `ra_wires` ids that
 * placement knows (`ra.place.signal_cable`, `ra.custom_block.signal_cable`). This module adds its
 * placement specs, cable display update, items, recipes, goggles and bundle to it, and runs its own
 * load and tick.
 */
object SignalModule : GameplayModule {
	override val ns = Ns.SIGNAL
	override val title = "Signal Networks"

	/** The three items, in bundle order. The cable is a wire with redstone in it; the Writer is built round a repeater, the Reader round a comparator and a target. */
	val items = listOf(
		WiresItem(WiresBlocks.item(SignalNetwork.CABLE, "Signal Cable", "minecraft:red_candle", "minecraft:conduit"),
			lore = listOf("Carries a redstone signal" to "gray", "any distance, without fading" to "gray"),
			recipe = WiresRecipe(listOf("CRC"), listOf("C" to Items.COPPER_INGOT, "R" to Items.REDSTONE), Items.REDSTONE, Criterion.INGREDIENT, count = 8)),
		WiresItem(WiresBlocks.item(SignalNetwork.WRITER, "Signal Writer", "minecraft:repeater", SignalNetwork.WRITER_BLOCK),
			lore = listOf("Puts the redstone level reaching it" to "gray", "on its signal network" to "gray"),
			recipe = WiresRecipe(listOf("CRC", "CKC", "CCC"), listOf("C" to Items.COPPER_INGOT, "R" to Items.REDSTONE, "K" to Items.REPEATER), Items.REPEATER, Criterion.INGREDIENT)),
		WiresItem(WiresBlocks.item(SignalNetwork.READER, "Signal Reader", "minecraft:target", "minecraft:target"),
			lore = listOf("Gives out its signal network's" to "gray", "level as redstone" to "gray"),
			recipe = WiresRecipe(listOf("CRC", "CKC", "CTC"), listOf("C" to Items.COPPER_INGOT, "R" to Items.REDSTONE, "K" to Items.COMPARATOR, "T" to Items.TARGET), Items.COMPARATOR, Criterion.INGREDIENT)),
	)

	/**
	 * Placement specs: all three are nodes of the `signal` class, holding nothing. `signal` tags the
	 * marker ra.wires.signal_node, which a Signal Cable links to; `dir:3` keeps the facing.
	 */
	private val specs = listOf(
		SignalNetwork.CABLE to """{block:"minecraft:conduit[waterlogged=false]",marker:"${SignalNetwork.CABLE}",signal:1b,net:"signal",capacity:0}""",
		SignalNetwork.WRITER to """{block:"${SignalNetwork.WRITER_BLOCK}",marker:"${SignalNetwork.WRITER}",signal:1b,dir:3,net:"signal",capacity:0,props:{duration:${SignalNetwork.DEFAULT_DURATION}}}""",
		SignalNetwork.READER to """{block:"minecraft:target",marker:"${SignalNetwork.READER}",signal:1b,dir:3,net:"signal",capacity:0}""",
	)

	/**
	 * Hooks into the Wires placement and display update. Called from [ra.RedstoneAdditions] before
	 * any part registers, since Wires reads both lists while it registers.
	 */
	fun hookIntoWires() {
		if (specs.first() !in extraSpecs) extraSpecs += specs
		val cable = "ra.custom_block.${SignalNetwork.CABLE}" to SignalNetwork.updateDisplays
		if (cable !in Common.extraDisplayUpdates) Common.extraDisplayUpdates += cable
	}

	override fun Ra.register() {
		for (it in items) block(it.block, placement = false, goggles = false)
		goggles += TagRoute("ra.custom_block.${SignalNetwork.CABLE}", SignalNetwork.cableGoggles)
		goggles += TagRoute("ra.custom_block.${SignalNetwork.WRITER}", SignalNetwork.writerGoggles)
		goggles += TagRoute("ra.custom_block.${SignalNetwork.READER}", SignalNetwork.readerGoggles)
		for (it in items) it.recipe?.let { r -> with(WiresBlocks) { recipe(it, r) } }
		bundles += GiveBundle("signal", "Signal Bundle", "Signal cables, writers and readers", Ns.SIGNAL, items.map { it.stackNbt() })

		with(SignalNetwork) { register() }

		pack.define(load) {
			with(SignalNetwork) { objectives() }
			moduleLoaded("Signal Networks loaded! (unreleased)", "red")
		}
		pack.define(tick!!) { function(SignalNetwork.tick) }
	}
}
