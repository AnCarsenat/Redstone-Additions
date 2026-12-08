package ra.migrations

import io.github.ayfri.kore.functions.Function
import ra.core.Ns
import ra.core.Obj
import ra.core.fn
import ra.core.raw
import ra.modules.gates.Sequencer

/**
 * 6.0.3 -> 6.0.4.
 *
 * The world part, if one is added, is a list of actions, one per change: an action must not
 * `return` (that would end the whole step and skip the actions after it).
 */
internal val m6_0_3 = migration("6.0.3", "6.0.4") {
	// Sequencer: a facing, for the track output (#128).
	entity("sequencer") { sequencerFacing() }
}

/**
 * As each Sequencer placed before 6.0.4, once.
 *
 * A 6.0.3 Sequencer had no facing (its marker says south, the default for a block without one)
 * and stepped from a rising edge on any side but the top. 6.0.4 reads the front as the track and
 * not as an input, so the facing chosen here is the one that loses the least: DOWN, unless the
 * block below is an iron or redstone block (it would become a one-block track), then north,
 * south, west, east by the same test, and down when all of them are. Up is never chosen, as it
 * would move the reset to the bottom. With no track in front, the Sequencer counts its `steps`
 * property as before, and its target blocks keep the analog level.
 *
 * The 6.0.3 carry (iron blocks in the cube lit on the last step only) is gone: a lit cube is put
 * back to iron. Skipped for a marker that already has a facing, so running it twice is harmless.
 */
private fun Function.sequencerFacing() {
	val T = Obj.TEMP
	val f = "#mg.seq"
	val body = fn(Ns.MIGRATIONS, "6.0.3-to-6.0.4/sequencer_facing") {
		raw("execute if entity @s[tag=ra.sequencer.lit] run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 minecraft:iron_block replace minecraft:redstone_block")
		raw("tag @s remove ra.sequencer.lit")
		raw("tag @s remove ra.sequencer.last")
		raw("scoreboard players set $f $T -1")
		for ((face, off) in listOf(0 to "~ ~-1 ~", 2 to "~ ~ ~-1", 3 to "~ ~ ~1", 4 to "~-1 ~ ~", 5 to "~1 ~ ~"))
			raw("execute if score $f $T matches -1 unless block $off minecraft:iron_block unless block $off minecraft:redstone_block run scoreboard players set $f $T $face")
		raw("execute if score $f $T matches -1 run scoreboard players set $f $T 0")
		for ((face, name, rot) in listOf(
			Triple(0, "down", "[0f,90f]"), Triple(2, "north", "[180f,0f]"), Triple(3, "south", "[0f,0f]"),
			Triple(4, "west", "[90f,0f]"), Triple(5, "east", "[-90f,0f]"),
		)) {
			raw("execute if score $f $T matches $face run data modify entity @s Rotation set value $rot")
			raw("execute if score $f $T matches $face run data modify entity @s data.status.facing set value \"$name\"")
		}
		raw("scoreboard players operation @s ${Obj.FACING} = $f $T")
		// A separate command, so `at @s` picks up the new rotation: the analog level and data.status.steps.
		raw("execute at @s run function ${Sequencer.output.asId()}")
	}
	raw("execute unless data entity @s data.status.facing at @s run function ${body.asId()}")
}
