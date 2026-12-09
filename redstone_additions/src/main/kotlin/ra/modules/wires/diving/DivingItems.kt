package ra.modules.wires.diving

import io.github.ayfri.kore.arguments.components.data.EquipmentSlot
import io.github.ayfri.kore.arguments.maths.Vec3f
import io.github.ayfri.kore.commands.AttributeModifierOperation
import io.github.ayfri.kore.features.enchantments.description
import io.github.ayfri.kore.features.enchantments.effects
import io.github.ayfri.kore.features.enchantments.effects.builders.applyImpulse
import io.github.ayfri.kore.features.enchantments.effects.builders.attribute
import io.github.ayfri.kore.features.enchantments.effects.builders.runFunction
import io.github.ayfri.kore.features.enchantments.effects.entity.amount
import io.github.ayfri.kore.features.enchantments.effects.entity.requirements
import io.github.ayfri.kore.features.enchantments.enchantment
import io.github.ayfri.kore.features.enchantments.locationChanged
import io.github.ayfri.kore.features.enchantments.maxCost
import io.github.ayfri.kore.features.enchantments.minCost
import io.github.ayfri.kore.features.enchantments.slots
import io.github.ayfri.kore.features.enchantments.supportedItems
import io.github.ayfri.kore.features.enchantments.tick
import io.github.ayfri.kore.features.enchantments.values.constantLevelBased
import io.github.ayfri.kore.features.predicates.conditions.entityProperties
import io.github.ayfri.kore.features.predicates.conditions.entityScores
import io.github.ayfri.kore.features.predicates.providers.ConstantContextIntProvider
import io.github.ayfri.kore.features.predicates.providers.ContextIntProviderBounds
import io.github.ayfri.kore.features.predicates.providers.ContextIntProviderRange
import io.github.ayfri.kore.features.predicates.sub.input
import io.github.ayfri.kore.features.predicates.sub.player
import io.github.ayfri.kore.features.predicates.sub.typeSpecific
import io.github.ayfri.kore.features.predicates.types.EntityTarget
import io.github.ayfri.kore.features.predicates.Predicate
import io.github.ayfri.kore.features.predicates.sub.flags
import io.github.ayfri.kore.features.predicates.sub.movement
import io.github.ayfri.kore.features.predicates.sub.y
import io.github.ayfri.kore.features.recipes.types.RecipeCategory
import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.Attributes
import io.github.ayfri.kore.generated.Items
import io.github.ayfri.kore.generated.arguments.types.AttributeModifierArgument
import ra.core.Ns
import ra.core.PackPart
import ra.core.Ra
import ra.core.block.Unlock
import ra.core.block.recipeResult
import ra.core.block.shapedRecipe
import ra.core.define
import ra.core.item.ItemSpec
import ra.core.raw
import ra.core.ref
import kotlin.math.cos
import kotlin.math.sin

/**
 * The diving gear: the Air Tank (a chestplate that breathes for you under water, filled at an
 * Air Charger from a gas network's oxygen) and the Heavy Boots (you sink and walk on the bottom).
 *
 * THE TANK BREATHES THROUGH AN ATTRIBUTE, NOT AN EFFECT. A charged tank carries a hidden
 * `oxygen_bonus` modifier at the attribute's maximum (1024): the game then spends one bubble of
 * the player's own air about every 1025 ticks instead of every tick, so fifteen minutes under
 * water cost some 18 bubbles of 300. No status effect is given, so there is no icon blinking at
 * the top of the screen, nothing to take back from the player when the tank comes off, and
 * nothing to clean up on uninstall: the modifier goes with the item. [AirTank] only counts the
 * seconds down and swaps the modifier out when the tank is empty.
 *
 * THE BOOTS COST NOTHING AT ALL. Walking speed in water is a plain item modifier
 * (`water_movement_efficiency`, Depth Strider III's value), which only ever acts in water. The
 * weight is the boots' own enchantment, `ra_wires:heavy`: a `location_changed` effect, like Soul
 * Speed's, adds gravity while the wearer is in water and the game takes it away again once they
 * step out, so a jump on land is a normal jump. The same enchantment gives a jump on the bottom
 * and runs [HeavyBoots]' hunger drain, which keeps the wearer from sprint-swimming.
 */
object DivingItems : PackPart {
	/** A full tank, in seconds of breathing under water: fifteen minutes. */
	const val AIR_MAX = 900

	/** Oxygen spent per second of breathing (mL). A full tank is [AIR_MAX] x this = 9000 mL. */
	const val ML_PER_SECOND = 10

	/** The tank's own `oxygen_bonus` modifier id. */
	const val BREATH_MODIFIER = "ra_wires:air_tank"

	/** The modifiers of an empty tank: an iron chestplate's armour, and no breath. */
	const val MODS_EMPTY = """[{type:"minecraft:armor",amount:6.0d,operation:"add_value",id:"minecraft:armor.chestplate",slot:"chest"}]"""

	/** A charged tank: the same armour, and the hidden breath. */
	const val MODS_CHARGED = """[{type:"minecraft:armor",amount:6.0d,operation:"add_value",id:"minecraft:armor.chestplate",slot:"chest"},{type:"minecraft:oxygen_bonus",amount:1024.0d,operation:"add_value",id:"$BREATH_MODIFIER",slot:"chest",display:{type:"hidden"}}]"""

	/** The first lore line, kept when [AirTank] rewrites the air line under it. */
	const val TANK_LORE_TOP = """{text:"Breathes for you under water",color:"gray",italic:false}"""
	const val TANK_LORE_HINT = """{text:"Fill it standing on an Air Charger",color:"dark_gray",italic:false}"""

	/** Iron boots' armour, and walking pace on the bottom. */
	private const val BOOTS_MODS = """[{type:"minecraft:armor",amount:2.0d,operation:"add_value",id:"minecraft:armor.boots",slot:"feet"},{type:"minecraft:water_movement_efficiency",amount:1.0d,operation:"add_value",id:"ra_wires:heavy_boots",slot:"feet"}]"""

	/**
	 * Gravity x10 in water. The game takes gravity / 16 off the wearer's rise each tick in water
	 * and holding jump adds 0.04: with gravity 0.8 that is 0.05 against 0.04, so jumping only
	 * slows the sinking (about 0.8 blocks a second instead of 4). Climbing out at a ledge still
	 * works: that push is 0.3 every tick the wearer walks into the ledge.
	 */
	private const val HEAVY_GRAVITY = 9f

	/**
	 * Sprint-swimming ignores gravity, so a swimmer who looks up would rise. Each tick a swimmer
	 * is going up, this pushes them down by 0.1 x (cos pitch + sin pitch) blocks/tick: at least
	 * 0.1 for any look from level to straight up, more than swimming (about 0.06) plus a jump
	 * (0.04) can add. They can still swim along the bottom or dive.
	 */
	private const val SWIM_PUSH_DOWN = 0.1f

	/**
	 * Upward speed of a jump on the bottom. In water the wearer keeps 0.8 of it each tick and loses
	 * 0.05 to the weight, while holding jump gives 0.04 back: 0.34 rises about 1.3 blocks with jump
	 * held (a land jump is 1.25), enough to step onto a block, and 0.75 on a tap.
	 */
	private const val JUMP_PUSH = 0.34

	private class JumpBand(val minPitch: Int, val maxPitch: Int, val forward: Float, val magnitude: Float)

	/**
	 * One impulse per [BAND] degrees of pitch. Direction (0, 1, f) turned by a look of pitch p has a world
	 * Y of cos p - f sin p: f = 1 looking up (p < 0), -1 looking down, so cos |p| + sin |p|. The
	 * magnitude is [JUMP_PUSH] over that band's smallest value: at least the full push, at most 8 %
	 * more. Pitch is whole degrees from HeavyBoots.PITCH, stored by the drain earlier this tick.
	 */
	private fun jumpBands(): List<JumpBand> = (0 until 90 / BAND).flatMap { k ->
		val lo = BAND * k
		val a = Math.toRadians(lo.toDouble())
		val b = Math.toRadians((lo + BAND).toDouble())
		val least = minOf(cos(a) + sin(a), cos(b) + sin(b))
		val magnitude = (JUMP_PUSH / least).toFloat()
		val hi = if (lo + BAND == 90) 90 else lo + BAND - 1
		listOf(
			JumpBand(lo, hi, -1f, magnitude),
			JumpBand(-hi, if (k == 0) -1 else -lo, 1f, magnitude),
		)
	}

	/** Degrees of pitch per jump band. */
	private const val BAND = 5

	private fun scoreRange(min: Int, max: Int) =
		ContextIntProviderRange(ContextIntProviderBounds(min = ConstantContextIntProvider(min), max = ConstantContextIntProvider(max)))

	/** In water, standing on the bottom, jump held, the cooldown over, and the pitch in min..max. */
	private fun Predicate.jumpReady(minPitch: Int, maxPitch: Int) {
		entityProperties {
			flags { isInWater = true; isOnGround = true }
			typeSpecific { player { input { jump = true } } }
		}
		entityScores(EntityTarget.THIS, mapOf(HeavyBoots.JUMP to scoreRange(0, 0), HeavyBoots.PITCH to scoreRange(minPitch, maxPitch)))
	}

	val airTank = ItemSpec.fromSnbt(
		"minecraft:iron_chestplate",
		"item_name" to "\"Air Tank\"",
		"rarity" to "\"uncommon\"",
		"lore" to """[$TANK_LORE_TOP,{text:"Air: ",color:"gray",italic:false,extra:[{text:"empty",color:"red"}]},$TANK_LORE_HINT]""",
		"custom_data" to "{ra:{air_tank:1b,air:0}}",
		"attribute_modifiers" to MODS_EMPTY,
	)

	val heavyBoots = ItemSpec.fromSnbt(
		"minecraft:iron_boots",
		"item_name" to "\"Heavy Boots\"",
		"rarity" to "\"uncommon\"",
		"lore" to """[{text:"You sink in water and walk on the bottom",color:"gray",italic:false},{text:"at your usual pace",color:"gray",italic:false}]""",
		"custom_data" to "{ra:{heavy_boots:1b}}",
		"attribute_modifiers" to BOOTS_MODS,
		"enchantments" to "{\"ra_wires:heavy\":1}",
	)

	val giveAirTank = ref(Ns.WIRES, "items/give_air_tank")
	val giveHeavyBoots = ref(Ns.WIRES, "items/give_heavy_boots")

	override fun Ra.register() {
		pack.define(giveAirTank) { give(airTank, "Air Tank") }
		pack.define(giveHeavyBoots) { give(heavyBoots, "Heavy Boots") }

		// Not in any enchanting table, loot or trade tag: only the boots carry it. The requirement
		// is re-tested by the game each time the wearer's block position changes, which is when
		// they step into or out of water.
		pack.enchantment("heavy") {
			namespace = Ns.WIRES.id
			description("Heavy")
			supportedItems(Items.IRON_BOOTS)
			minCost(1, 0)
			maxCost(1, 0)
			anvilCost = 8
			slots(EquipmentSlot.FEET)
			effects {
				locationChanged {
					attribute(
						AttributeModifierArgument("heavy_boots_gravity", Ns.WIRES.id),
						Attributes.GRAVITY,
						AttributeModifierOperation.ADD_MULTIPLIED_BASE,
					) {
						amount(HEAVY_GRAVITY)
						requirements { entityProperties { flags { isInWater = true } } }
					}
				}
				// Local ^up and ^forward, both backwards, then only the world Y kept: a push down
				// for any look between level and straight up (see SWIM_PUSH_DOWN).
				tick {
					// The hunger drain (see HeavyBoots), and the jump cooldown's count down.
					runFunction(HeavyBoots.drain) {
						requirements { entityProperties { flags { isInWater = true } } }
					}
					// A jump on the bottom: in deep water the game only swims up 0.04 a tick, which the
					// weight cancels. The game turns an impulse's direction with the look, so a push
					// along local up shrinks to nothing looking down. Up plus forward (looking up) or
					// back (looking down) gives cos + sin of the pitch, 1 to 1.41: one band per BAND
					// degrees divides that out (see jumpBands).
					for (band in jumpBands()) {
						applyImpulse(coordinateScale = Vec3f(0f, 1f, 0f), direction = Vec3f(0f, 1f, band.forward), magnitude = constantLevelBased(band.magnitude)) {
							requirements { jumpReady(band.minPitch, band.maxPitch) }
						}
					}
					runFunction(HeavyBoots.jumped) {
						requirements { jumpReady(-90, 90) }
					}
					applyImpulse(coordinateScale = Vec3f(0f, 1f, 0f), direction = Vec3f(0f, -1f, -1f), magnitude = constantLevelBased(SWIM_PUSH_DOWN)) {
						requirements {
							entityProperties {
								flags { isSwimming = true }
								movement { y(0.5, 1000) }
							}
						}
					}
				}
			}
		}

		pack.shapedRecipe(Ns.WIRES, "air_tank", airTank.recipeResult(Items.IRON_CHESTPLATE), Unlock(Items.IRON_CHESTPLATE), RecipeCategory.EQUIPMENT) {
			pattern("ICI", "BXB", " I ")
			key("I", Items.IRON_INGOT); key("C", Items.COPPER_INGOT); key("B", Items.GLASS_BOTTLE); key("X", Items.IRON_CHESTPLATE)
		}
		pack.shapedRecipe(Ns.WIRES, "heavy_boots", heavyBoots.recipeResult(Items.IRON_BOOTS), Unlock(Items.IRON_BOOTS), RecipeCategory.EQUIPMENT) {
			pattern("IXI", "P P")
			key("I", Items.IRON_INGOT); key("X", Items.IRON_BOOTS); key("P", Items.HEAVY_WEIGHTED_PRESSURE_PLATE)
		}
	}

	private fun Function.give(item: ItemSpec, name: String) {
		raw("give @s ${item.giveArg()}")
		raw("""tellraw @s [{text:"[RA] ",color:"gold"},{text:"Received ",color:"gray"},{text:"$name",color:"aqua"}]""")
	}
}
