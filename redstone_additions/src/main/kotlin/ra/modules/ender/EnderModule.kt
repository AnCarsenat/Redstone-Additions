package ra.modules.ender

import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.scoreboard.scoreboard
import ra.core.GameplayModule
import ra.core.GiveBundle
import ra.core.Ns
import ra.core.Ra
import ra.core.define
import ra.core.raw
import ra.core.ref
import ra.modules.ender.FluidVault.registerFluidVault
import ra.modules.ender.ItemVault.registerItemVault
import ra.modules.ender.PowerVault.registerPowerVault
import ra.modules.ender.TeleportAnchor.registerTeleportAnchor
import ra.modules.ender.AnchorTerminal.registerAnchorTerminal
import ra.modules.ender.chooser.Chooser
import ra.modules.ender.chooser.Chooser.registerChooser
import ra.modules.ender.chooser.ChooserInput
import ra.modules.ender.tablet.AnchorTablet
import ra.modules.ender.tablet.AnchorTablet.registerAnchorTablet
import ra.modules.ender.tablet.Overstar
import ra.modules.ender.tablet.Overstar.registerOverstar
import io.github.ayfri.kore.arguments.scores.ScoreboardCriteria
import ra.modules.ender.anchors.AnchorTable.registerAnchorTable
import ra.modules.ender.debug.EnderDebug.registerEnderDebug
import ra.modules.ender.link.Link.registerLink
import ra.modules.ender.tools.Anchor.registerAnchorTools
import ra.core.moduleLoaded
import ra.core.executeRun
import ra.core.block.markerSel

/**
 * Ender Links (`ra_ender`): remote vaults (items, fluid, EU) and teleport anchors.
 * See [EnderIds] for how a link works.
 */
object EnderModule : GameplayModule {
	override val ns = Ns.ENDER
	override val title = "Ender Links"

	override fun Ra.register() {
		// Registration order is the placement-handler order of the beet #ra:placement_handlers.
		registerItemVault()
		registerFluidVault()
		registerPowerVault()
		registerTeleportAnchor()
		registerAnchorTable()
		registerAnchorTerminal()
		registerAnchorTablet()
		registerOverstar()
		registerChooser()
		registerLink()
		registerAnchorTools()
		registerEnderDebug()

		val blocks = listOf(ItemVault.block, FluidVault.block, PowerVault.block, TeleportAnchor.block, AnchorTerminal.block)

		pack.define(load) {
			scoreboard.objectives.add(EnderIds.CD)
			// Teleport cooldowns: on the anchor, and on the player who just arrived.
			scoreboard.objectives.add(EnderIds.TP_CD)
			scoreboard.objectives.add(EnderIds.GRACE)
			// The destination menu (Anchor Terminal, Anchor Tablet).
			scoreboard.objectives.add(Chooser.GO, ScoreboardCriteria.TRIGGER)
			for (o in listOf(Chooser.MENU, Chooser.SRC, ChooserInput.PEND, ChooserInput.REQ) + AnchorTablet.objectives)
				scoreboard.objectives.add(o)
			for (o in AnchorTerminal.objectives) raw("scoreboard objectives add $o")

			for (b in blocks) function(b.fn("register_block"))

			moduleLoaded("Ender links loaded!", "light_purple")
		}

		pack.define(tick!!) {
			// Same reason as the anchor cooldown: a player with no grace score at all would never
			// match the selector that looks for one at or below zero. Seeded before the anchors run,
			// not after: a player who has never teleported has no score at all until this line
			// gives them one.
			raw("scoreboard players add @a ${EnderIds.GRACE} 0")

			// The vaults' once-a-second resync (see vaultSetup): 0 on one tick in twenty.
			raw("scoreboard players add ${EnderIds.RESYNC} ${EnderIds.CD} 1")
			raw("execute if score ${EnderIds.RESYNC} ${EnderIds.CD} matches 20.. run scoreboard players set ${EnderIds.RESYNC} ${EnderIds.CD} 0")

			// Each block's tick opens with several @e scans over its own markers, so a world with
			// none of them still paid for the scans. One existence check each is cheaper than the
			// four or five selectors behind it.
			for (b in blocks) executeRun("if entity ${b.markerSel("limit=1")}", b.tick)

			// Arrival grace, so a player landing on an anchor that is itself powered is not bounced
			// straight back.
			raw("execute if entity @a[scores={${EnderIds.GRACE}=1..}] run scoreboard players remove @a[scores={${EnderIds.GRACE}=1..}] ${EnderIds.GRACE} 1")

			// The destination menu: a click, a finished Input Form, a menu to take back. One
			// selector each while nobody has one open. After ra_lib:input/tick (ra:tick runs the
			// modules after it), so a book signed this tick is read this tick.
			raw("execute as @a[scores={${Chooser.GO}=1..}] at @s run function ${Chooser.act.asId()}")
			raw("execute as @a[scores={${ChooserInput.PEND}=1..}] run function ${ChooserInput.answer.asId()}")
			raw("execute as @a[scores={${Chooser.MENU}=1..}] run function ${Chooser.expire.asId()}")
		}

		// Give every RA Ender block.
		pack.define(ref(ns, "items/give_all")) {
			for (b in blocks) function(b.give)
			function(AnchorTablet.give)
			function(Overstar.give)
		}

		bundles += GiveBundle(
			"ender", "Ender Bundle", "Remote vaults, teleport anchors, terminal, tablet and an Overstar", ns,
			listOf(ItemVault.item, FluidVault.item, PowerVault.item, TeleportAnchor.item, AnchorTerminal.item, AnchorTablet.item, Overstar.item).map { it.stackNbt() },
		)
	}
}
