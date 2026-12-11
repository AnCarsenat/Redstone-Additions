package ra.migrations

import io.github.ayfri.kore.functions.Function
import ra.core.Ns
import ra.core.Obj
import ra.core.block.breakCloud
import ra.core.block.breakSound
import ra.core.fn
import ra.core.raw
import ra.modules.automation.fakeplayer.FakePlayer

/**
 * 6.0.4 -> 6.0.5.
 *
 * The world part is a list of actions, one per change: add yours as one more call in `world { }`
 * and a private function below (a second `world { }` fails the build). An action must not
 * `return` (that would end the whole step and skip the actions after it); guard each line with
 * `execute if/unless` instead.
 */
internal val m6_0_4 = migration("6.0.4", "6.0.5") {
	world {
		// The Fake Player's mob sweep is gone (#251): the loaded mobs it spawned are let go now.
		releaseFakePlayerMobs()
	}

	// The disabled Fake Player no longer has a break check (#251): a leftover one is removed here.
	entity("fake_player") { removeFakePlayer() }
}

/**
 * The mobs [sel] picks that a Fake Player spawned go back to the vanilla rules, as the old sweep
 * let them go: persistence off (a mob a player named keeps its own) and both tags removed.
 */
private fun Function.releaseMobs(sel: String) {
	raw("execute as @e[$sel] unless data entity @s CustomName run data modify entity @s PersistenceRequired set value 0b")
	raw("tag @e[$sel] remove ${FakePlayer.HELD}")
	raw("tag @e[$sel] remove ${FakePlayer.MOB}")
}

/**
 * Every loaded mob a Fake Player spawned is released now, rather than by a sweep that waited 30 to
 * 60 seconds; the sweep's counter goes with it.
 */
private fun Function.releaseFakePlayerMobs() {
	releaseMobs("tag=${FakePlayer.MOB}")
	raw("tag @e[tag=${FakePlayer.HELD}] remove ${FakePlayer.HELD}")
	raw("scoreboard players reset #fp.sweep ${Obj.TEMP}")
}

/**
 * As a Fake Player marker, at it. The mobs it held (within [FakePlayer.HOLD] blocks, in chunks
 * loaded only now) are released, the head goes with the break sound and cloud, and the marker
 * goes. No item comes back: it could not be placed any more (the block is disabled and has no
 * placement), and the blocks 6.0.4 removed gave none either. A marker whose head is already gone
 * (broken while the pack was off) only loses the marker.
 */
private fun Function.removeFakePlayer() {
	val body = fn(Ns.MIGRATIONS, "6.0.4-to-6.0.5/remove_fake_player") {
		releaseMobs("tag=${FakePlayer.MOB},distance=..${FakePlayer.HOLD}")
		raw("execute if block ~ ~ ~ minecraft:player_head run setblock ~ ~ ~ minecraft:air")
		breakSound()
		breakCloud()
		raw("kill @s")
	}
	raw("execute at @s run function ${body.asId()}")
}
