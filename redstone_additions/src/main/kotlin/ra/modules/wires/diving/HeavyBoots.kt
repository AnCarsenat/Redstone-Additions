package ra.modules.wires.diving

import io.github.ayfri.kore.functions.Function
import ra.core.Ns
import ra.core.PackPart
import ra.core.Ra
import ra.core.define
import ra.core.executeRun
import ra.core.raw
import ra.core.ref

/**
 * The Heavy Boots' functions: the hunger drain that stops sprint-swimming, its refund, and the
 * cooldown of the jump on the bottom. The weight itself is the boots' enchantment ([DivingItems]).
 *
 * NO SPRINT, NO SWIM. The game lets nobody sprint (and so nobody swim) with 6 food or less. While
 * the wearer is in water, [drain] gives them Hunger 255 until their food is down to [FOOD_FLOOR],
 * counting every point it takes in [DEBT]. Out of the water the Hunger stops at once, and after
 * [REFUND_DELAY] ticks (at once with the boots off) [restore] gives the points back with one tick
 * of Saturation (which adds food and twice as much saturation), so
 * the dive costs nothing: only food the player would have lost anyway stays lost. The drain takes
 * about 6 seconds from a full bar; the boots' downward push keeps a swimmer down until then.
 *
 * NOTHING RUNS FOR PLAYERS WITHOUT THE BOOTS. [drain] is the enchantment's own `tick` effect, so it
 * runs only for a wearer in water. The per-tick pass in the wires tick only looks at players
 * tagged [DRAINED] or [FED].
 */
object HeavyBoots : PackPart {
	/** Food the drain stops at: under the 7 the game needs for sprinting, above starving. */
	const val FOOD_FLOOR = 3

	/** Ticks between two jumps on the bottom: more than the server takes to see the player leave the ground. */
	const val JUMP_COOLDOWN = 5

	/** Ticks out of the water before the food comes back: bobbing at the surface does not restart the drain. */
	const val REFUND_DELAY = 40

	/** Food points the drain has taken and not given back yet. */
	const val DEBT = "ra.wires.hb"

	/** Food at the last count, to see what our Hunger took since. */
	const val LAST = "ra.wires.hbl"

	/** Ticks left before the next jump on the bottom. Set by [jumped], counted down by [drain]. */
	const val JUMP = "ra.wires.hbj"

	/** The wearer's pitch in whole degrees (-90 up .. 90 down), for the jump (see DivingItems). */
	const val PITCH = "ra.wires.hbp"

	/** Ticks a drained player has been out of the water. */
	const val OUT = "ra.wires.hbo"

	/** Deaths, to drop the debt of a player who died drained: they respawn with a full bar. */
	const val DEATHS = "ra.wires.hbd"

	const val DRAINED = "ra.wires.hb_drained"
	const val FED = "ra.wires.hb_fed"

	private const val T = "ra.wires.tmp"

	/** The boots' enchantment, which is what drains: an anvil can put it on other iron boots. */
	private const val WORN = """items entity @s armor.feet *[minecraft:enchantments~[{enchantments:"ra_wires:heavy"}]]"""
	private const val IN_WATER = """{type:"minecraft:entity_properties",entity:"this",predicate:{"minecraft:flags":{is_in_water:true}}}"""
	private const val OUR_HUNGER = """{type:"minecraft:entity_properties",entity:"this",predicate:{"minecraft:effects":{"minecraft:hunger":{amplifier:255}}}}"""

	/** Enchantment `tick` effect, as a wearer in water. */
	val drain = ref(Ns.WIRES, "diving/heavy_drain")

	/** Enchantment `tick` effect, right after the jump impulse. */
	val jumped = ref(Ns.WIRES, "diving/heavy_jumped")

	/** Wires tick. */
	val tick = ref(Ns.WIRES, "diving/heavy_tick")
	private val outside = ref(Ns.WIRES, "diving/heavy_outside")
	private val restore = ref(Ns.WIRES, "diving/heavy_restore")
	private val feed = ref(Ns.WIRES, "diving/heavy_feed")

	/** In the wires load. */
	fun Function.objectives() {
		for (o in listOf(DEBT, LAST, JUMP, PITCH, OUT)) raw("scoreboard objectives add $o dummy")
		raw("scoreboard objectives add $DEATHS deathCount")
	}

	/** Adds to [DEBT] what our Hunger took since [LAST], and moves [LAST] on. */
	private fun Function.countDrop() {
		raw("execute store result score #hb.food $T run data get entity @s foodLevel")
		raw("scoreboard players operation #hb.d $T = @s $LAST")
		raw("scoreboard players operation #hb.d $T -= #hb.food $T")
		raw("execute if score #hb.d $T matches 1.. if predicate $OUR_HUNGER run scoreboard players operation @s $DEBT += #hb.d $T")
		raw("scoreboard players operation @s $LAST = #hb.food $T")
	}

	override fun Ra.register() {
		pack.define(drain) {
			raw("execute store result score @s $PITCH run data get entity @s Rotation[1]")
			raw("scoreboard players add @s $JUMP 0")
			raw("execute if score @s $JUMP matches 1.. run scoreboard players remove @s $JUMP 1")
			// Food cannot drop in creative or spectator: no drain, no Hunger icon.
			raw("execute unless entity @s[gamemode=!creative,gamemode=!spectator] run return 0")
			raw("scoreboard players set @s $OUT 0")
			raw("execute unless entity @s[tag=$DRAINED] store result score @s $LAST run data get entity @s foodLevel")
			raw("execute unless entity @s[tag=$DRAINED] run scoreboard players set @s $DEBT 0")
			raw("tag @s add $DRAINED")
			countDrop()
			raw("execute if score #hb.food $T matches ${FOOD_FLOOR + 1}.. run return run effect give @s minecraft:hunger 1 255 true")
			raw("execute if predicate $OUR_HUNGER run effect clear @s minecraft:hunger")
		}

		pack.define(jumped) { raw("scoreboard players set @s $JUMP $JUMP_COOLDOWN") }

		pack.define(tick) {
			// Saturation given last tick has fed once: take it off before it feeds again.
			raw("execute as @a[tag=$FED] run effect clear @s minecraft:saturation")
			raw("tag @a[tag=$FED] remove $FED")
			// Died drained: the respawn bar is full, nothing to give back.
			raw("scoreboard players set @a[tag=$DRAINED,scores={$DEATHS=1..}] $DEBT 0")
			raw("tag @a[tag=$DRAINED,scores={$DEATHS=1..}] remove $DRAINED")
			raw("scoreboard players reset @a[scores={$DEATHS=1..}] $DEATHS")
			executeRun("as @a[tag=$DRAINED] unless $WORN", restore)
			executeRun("as @a[tag=$DRAINED] unless predicate $IN_WATER", outside)
		}

		// Out of the water: the Hunger stops now, the food comes back after REFUND_DELAY ticks.
		pack.define(outside) {
			countDrop()
			raw("execute if predicate $OUR_HUNGER run effect clear @s minecraft:hunger")
			raw("scoreboard players add @s $OUT 1")
			executeRun("if score @s $OUT matches $REFUND_DELAY..", restore)
		}

		pack.define(restore) {
			raw("tag @s remove $DRAINED")
			raw("scoreboard players set @s $OUT 0")
			countDrop()
			raw("execute if predicate $OUR_HUNGER run effect clear @s minecraft:hunger")
			raw("execute if score @s $DEBT matches 21.. run scoreboard players set @s $DEBT 20")
			raw("execute unless score @s $DEBT matches 1.. run return 0")
			raw("execute store result storage ra:wires hb.amp int 1 run scoreboard players remove @s $DEBT 1")
			raw("function ${feed.asId()} with storage ra:wires hb")
			raw("data remove storage ra:wires hb")
			raw("scoreboard players set @s $DEBT 0")
			raw("tag @s add $FED")
		}

		// Saturation n+1 for one tick: n+1 food back.
		pack.define(feed) { raw("\$effect give @s minecraft:saturation 1 \$(amp) true") }
	}
}
