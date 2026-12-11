package ra.migrations

import io.github.ayfri.kore.functions.Function
import ra.core.Ns
import ra.core.Obj
import ra.core.block.breakCloud
import ra.core.block.breakSound
import ra.core.block.dropItem
import ra.core.fn
import ra.core.raw
import ra.modules.automation.fakeplayer.FakePlayer

/**
 * 6.0.4 -> 6.0.5.
 *
 * The world part is a list of actions, one per change: an action must not `return` (that would
 * end the whole step and skip the actions after it).
 */
internal val m6_0_4 = migration("6.0.4", "6.0.5") {
	// The disabled Fake Player no longer has a break check or a mob sweep (#251): a leftover one
	// is broken here, and the mobs Fake Players spawned are let go.
	world { releaseFakePlayerMobs() }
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
 * As a Fake Player marker, at it: what its break did. The mobs it held (within
 * [FakePlayer.HOLD] blocks, in chunks loaded only now) are released, the head goes, its item drops
 * as a broken one dropped it, with the break sound and cloud, and the marker goes. A marker whose
 * head is already gone (broken while the pack was off) still drops the item, as the old break
 * check did.
 */
private fun Function.removeFakePlayer() {
	val body = fn(Ns.MIGRATIONS, "6.0.4-to-6.0.5/remove_fake_player") {
		releaseMobs("tag=${FakePlayer.MOB},distance=..${FakePlayer.HOLD}")
		raw("execute if block ~ ~ ~ minecraft:player_head run setblock ~ ~ ~ minecraft:air")
		dropItem(FakePlayer.item)
		breakSound()
		breakCloud()
		raw("kill @s")
	}
	raw("execute at @s run function ${body.asId()}")
}
