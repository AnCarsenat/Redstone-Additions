package ra.migrations

import io.github.ayfri.kore.functions.Function
import ra.core.Ns
import ra.core.block.targetPowerFill
import ra.core.fn
import ra.core.raw

/**
 * 6.0.3 -> 6.0.4.
 *
 * The world part, if one is added, is a list of actions, one per change: an action must not
 * `return` (that would end the whole step and skip the actions after it).
 */
internal val m6_0_3 = migration("6.0.3", "6.0.4") {
	// The Sequencer, the Note Sequencer and the Jukebox Controller are gone (#226).
	world { removedBlocksStorage() }
	entity("sequencer") { removeSequencer() }
	entity("note_sequencer") { removeBlock("note_sequencer", "minecraft:chiseled_quartz_block") }
	entity("jukebox_controller") { removeJukeboxController() }
	// The Wire's look is wider (#227): its displays are drawn again at the new size.
	// The Analog Receiver is a locked barrel now (#229): the amethyst block becomes one, and the
	// next resync fills it for its level.
	entity("analog_receiver") { receiverToBarrel() }
	entity("electric_wire") { raw("execute at @s run function ${ra.modules.wires.common.Common.updateWireDisplays.asId()}") }
}

/** The removed blocks' ids. */
private val REMOVED = listOf("sequencer", "note_sequencer", "jukebox_controller")

/**
 * Their Data Handler schemas, which only their own `register_block` wrote, and the Jukebox
 * Controller's poll schedule, which would call a function that no longer exists.
 */
private fun Function.removedBlocksStorage() {
	raw("schedule clear ra_audio:poll/run")
	for (id in REMOVED) {
		raw("data remove storage ra:dh types.$id")
		raw("data remove storage ra:dh order.$id")
		raw("data remove storage ra:dh defaults.$id")
	}
	raw("data remove storage ra:temp au")
	raw("data remove storage ra:temp ns")
}

/**
 * As the marker of a removed block, at it: the block goes, with no item (no refund, by the
 * maintainer's decision), and so does the marker. A marker whose block is already something else
 * (broken while the pack was off) only loses the marker.
 */
private fun Function.removeBlock(id: String, physical: String) {
	val body = fn(Ns.MIGRATIONS, "6.0.3-to-6.0.4/remove_$id") {
		raw("execute if block ~ ~ ~ $physical run setblock ~ ~ ~ minecraft:air")
		raw("kill @s")
	}
	raw("execute at @s run function ${body.asId()}")
}

/**
 * A 6.0.3 Sequencer lit the iron blocks of its 3x3x3 cube on its last step, and a 6.0.4 build
 * lit one block of its track: both are put back to iron. Its target blocks are set back to 0.
 */
private fun Function.removeSequencer() {
	val unlightTrack = fn(Ns.MIGRATIONS, "6.0.3-to-6.0.4/sequencer_unlight") {
		raw("\$execute positioned ^ ^ ^\$(lit) if block ~ ~ ~ minecraft:redstone_block run setblock ~ ~ ~ minecraft:iron_block")
	}
	val body = fn(Ns.MIGRATIONS, "6.0.3-to-6.0.4/remove_sequencer") {
		raw("execute if entity @s[tag=ra.sequencer.lit] run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 minecraft:iron_block replace minecraft:redstone_block")
		raw("execute if data entity @s data.status.lit unless data entity @s data.status{lit:0} run function ${unlightTrack.asId()} with entity @s data.status")
		raw(targetPowerFill(1, "0"))
		raw("execute if block ~ ~ ~ minecraft:smooth_quartz run setblock ~ ~ ~ minecraft:air")
		raw("kill @s")
	}
	raw("execute at @s rotated as @s run function ${body.asId()}")
}

/** The disc a Jukebox Controller was holding is the player's: it drops. The block does not. */
private fun Function.removeJukeboxController() {
	val body = fn(Ns.MIGRATIONS, "6.0.3-to-6.0.4/remove_jukebox_controller") {
		raw("""execute if data entity @s data.data.held run summon minecraft:item ~ ~ ~ {Tags:["ra","ra.mg.disc"],Item:{id:"minecraft:stone",count:1}}""")
		raw("execute if data entity @s data.data.held run data modify entity @n[type=minecraft:item,tag=ra.mg.disc] Item set from entity @s data.data.held")
		raw("tag @e[type=minecraft:item,tag=ra.mg.disc] remove ra.mg.disc")
		raw("execute if block ~ ~ ~ minecraft:waxed_copper_bulb run setblock ~ ~ ~ minecraft:air")
		raw("kill @s")
	}
	raw("execute at @s run function ${body.asId()}")
}

/** As an Analog Receiver marker: its amethyst block becomes the locked barrel, filled on the next resync. */
private fun Function.receiverToBarrel() {
	val body = fn(Ns.MIGRATIONS, "6.0.3-to-6.0.4/analog_receiver_barrel") {
		raw("setblock ~ ~ ~ ${ra.modules.wireless.AnalogReceiver.PHYSICAL}")
		raw("function ${ra.modules.wireless.AnalogReceiver.lock.asId()}")
		raw("tag @s remove ra.wl.synced")
	}
	raw("execute at @s if block ~ ~ ~ minecraft:amethyst_block run function ${body.asId()}")
}
