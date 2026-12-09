package ra.hub

import io.github.ayfri.kore.arguments.numbers.ticks
import io.github.ayfri.kore.arguments.selector.scores
import io.github.ayfri.kore.arguments.scores.greaterThanOrEqualTo
import io.github.ayfri.kore.arguments.scores.lessThanOrEqualTo
import io.github.ayfri.kore.arguments.types.literals.allPlayers
import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.execute.execute
import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.schedule
import io.github.ayfri.kore.commands.scoreboard.scoreboard
import io.github.ayfri.kore.commands.tag
import io.github.ayfri.kore.functions.Function
import ra.RedstoneAdditions
import ra.api.Goggles
import ra.api.ModulesApi
import ra.api.RaLib
import ra.api.Settings
import ra.api.Tools
import ra.core.Ns
import ra.core.Ra
import ra.core.hook
import ra.core.define
import ra.core.raw
import ra.hub.placement.detectBats

/**
 * Tools whose "in use" tag is refreshed every tick by their click advancement. A tag that was
 * not refreshed this tick means the player stopped clicking. (The debug-only input handler's
 * pair stays disabled, as in beet.)
 */
private val ACTIVE_TOOLS = listOf("cdh", "dh", "wrench", "clip", "meter", "remote", "pager", "lens", "input_handler")

internal fun Ra.registerTick() {
	// OWN TICK ENTRIES, BEFORE ra:tick. The game gives every function in #minecraft:tick, and every
	// scheduled function, its own budget of max_command_sequence_length commands (65,536 by
	// default; called maxCommandChainLength before 1.21.11). Everything one call runs shares that
	// budget, so a transport rebuild too big for it used to stop every module tick, the Goggles and
	// the menu triggers behind it in ra:tick, one tick in five. In its own entry a cut rebuild only
	// cuts itself (#42).
	//
	// #minecraft:tick runs before the scheduled functions of the same tick, so these still run
	// before the module ticks, as they did inside ra:tick. The purge clean-up and the migration
	// pass come with the rebuild, in the same order as before, so a rebuild never sees a marker
	// from before a purge or one an older version saved. Each is its own entry: tag entries are
	// separate calls, each with its own budget.
	pack.hook(Ns.MINECRAFT, "tick", Settings.Purge.tick)
	pack.hook(Ns.MINECRAFT, "tick", ModulesApi.Migrations.entities)
	pack.hook(Ns.MINECRAFT, "tick", RaLib.Transport.tick)

	pack.define(tick) {
		// RESCHEDULE FIRST. A tick that runs past max_command_sequence_length is cut off where it
		// stands, and when this line sat near the end, the cut took the reschedule with it: the
		// whole pack stopped until somebody ran /reload. Up here it has already happened. Nothing
		// below depends on it running late -- `replace` only moves the next run, and the next run
		// is a tick away either way.
		schedule(tick).replace(1.ticks)

		toolTagCleanup()

		// The purge clean-up, the migration pass and the transport rebuild ran here until 6.0.4.
		// They are now their own #minecraft:tick entries (above), which run before this function
		// in the same tick.

		// Settings: seed per-player defaults and collect menu clicks. Early, because the module
		// ticks below emit sounds and particles that are filtered on those scores.
		function(Settings.tick)

		function(RaLib.Input.tick)

		// The Input Data Handler menu's buttons.
		function(ra.tools.inputdatahandler.InputDataHandler.tick)

		// Non-OP input data handler actions.
		function(Tools.DataHandler.tick)

		// Settings typed input, collected in the same place and for the same reason: this is after
		// ra_lib:input/tick, so a form finished this tick is seen this tick.
		function(Settings.inputTick)

		function(detectBats)

		// Markers are NOT re-centred here any more. This used to teleport every custom block
		// marker in the world onto its block centre, every tick; a marker has no physics and
		// nothing in the pack moves one, and placement summons it at the centre already
		// (#ra:placement_handlers runs at `align xyz positioned ~0.5 ~0.5 ~0.5`). A marker an
		// older version left off-centre is straightened once by the 6.0.1 migration.

		for (module in RedstoneAdditions.modules) module.tick?.let { function(it) }

		function(Goggles.tick)

		menuTriggers()
	}
}

private fun Function.toolTagCleanup() {
	for (tool in ACTIVE_TOOLS) tag(allPlayers { tag = "ra.${tool}_active"; tag = !"ra.${tool}_clicked" }) { remove("ra.${tool}_active") }
	for (tool in ACTIVE_TOOLS) tag(allPlayers { tag = "ra.${tool}_clicked" }) { remove("ra.${tool}_clicked") }
}

/**
 * TOOL MENU TRIGGERS, HANDED OUT WHILE THE TOOL IS HELD.
 *
 * `ra.wrench` and `ra.dh.action` carry which row of a menu was clicked. They are no use to
 * somebody who is not holding the tool that prints that menu, and an enabled trigger shows up in
 * everyone's /trigger completion regardless -- so they are enabled while the tool is in hand and
 * reset when the grace window runs out.
 *
 * The window exists because putting the tool away to read the menu it just printed is a normal
 * thing to do, and disarming the buttons the instant a player switches slots would make the
 * menus feel broken.
 *
 * Resetting the score is what actually takes a trigger back: the enabled flag is stored with the
 * score, so removing one removes the other.
 */
private fun Function.menuTriggers() {
	raw("execute as @a if items entity @s weapon.mainhand *[minecraft:custom_data~{ra:{wrench:1b}}] run scoreboard players set @s $HOLD_WRENCH 200")
	raw("execute as @a if items entity @s weapon.mainhand *[minecraft:custom_data~{ra:{data_handler:1b}}] run scoreboard players set @s $HOLD_DH 200")

	for (hold in listOf(HOLD_WRENCH, HOLD_DH)) execute {
		asTarget(allPlayers { scores { hold greaterThanOrEqualTo 1 } })
		run { scoreboard.players.remove(self(), hold, 1) }
	}

	val holdingWrench = allPlayers { scores { HOLD_WRENCH greaterThanOrEqualTo 1 } }
	val holdingDh = allPlayers { scores { HOLD_DH greaterThanOrEqualTo 1 } }
	scoreboard.players.enable(holdingWrench, WRENCH)
	scoreboard.players.enable(holdingDh, DH_ACTION)
	scoreboard.players.enable(holdingDh, EDIT_TYPE)

	for ((hold, trigger) in listOf(HOLD_WRENCH to WRENCH, HOLD_DH to DH_ACTION, HOLD_DH to EDIT_TYPE)) execute {
		asTarget(allPlayers { scores { hold lessThanOrEqualTo 0 } })
		run { scoreboard.players.reset(self(), trigger) }
	}

	execute {
		asTarget(allPlayers { scores { WRENCH greaterThanOrEqualTo 1 } })
		at(self())
		run { function(Tools.Wrench.menuAction) }
	}
}
