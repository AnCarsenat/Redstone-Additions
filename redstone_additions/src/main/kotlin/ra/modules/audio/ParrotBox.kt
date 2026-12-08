package ra.modules.audio

import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.generated.Items
import ra.core.Admin
import ra.core.Admin.readCappedProperty
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.TextFormat
import ra.core.block.CustomBlock
import ra.core.block.Unlock
import ra.core.block.blockOnBreak
import ra.core.block.dropItem
import ra.core.block.finishPlacement
import ra.core.block.gogglesHeader
import ra.core.block.markerSel
import ra.core.block.newMarkerSel
import ra.core.block.placeBlock
import ra.core.block.placementGuard
import ra.core.block.recipeResult
import ra.core.block.setOnNew
import ra.core.block.shapedRecipe
import ra.core.block.stackedPropLine
import ra.core.block.stackedStatusLine
import ra.core.blockRegisterMessage
import ra.core.define
import ra.core.item.loreItem
import ra.core.item.loreLine
import ra.core.raw
import ra.core.text

/**
 * Parrot in a Box (#228): the Alarm's idea with any sound. While powered, it plays its `sound` (a
 * sound id, typed in the Data Handler) every `interval` ticks, at its `volume` and `pitch`, for
 * every player within `range`.
 *
 * BALANCE. Players get a sound that carries no further than a vanilla one: `volume` at most 100 %
 * (a sound at full volume is heard 16 blocks away), `range` at most [MAX_RANGE], one sound a
 * second at most ([MIN_INTERVAL]). Admins have no limits: a volume over 100 % carries 16 blocks per
 * 100 %, as `/playsound` does.
 *
 * THE SOUND ID is player text pasted into `/playsound` through a macro, so it is a
 * [TextFormat.ID] property: one bare word of `a-z 0-9 _ . + - : / #`, checked when it is set, so
 * it can only ever be the sound argument. An id the game does not know plays nothing.
 *
 * POWER. The block is a waxed copper bulb, whose `powered` state is the input: one block test per
 * box per tick, no redstone read. (The bulb's light toggles on each pulse, as in vanilla.)
 *
 * TIMING. As the Alarm: `ra.cooldown` on the marker is the game time of the next sound.
 */
object ParrotBox {
	const val PHYSICAL = "minecraft:waxed_copper_bulb"
	val block = CustomBlock(Ns.AUDIO, "parrot_box", "Parrot in a Box", model = "minecraft:parrot_spawn_egg", physical = PHYSICAL)
	val item = block.loreItem {
		lore(
			loreLine("Plays any sound while powered", "gray"),
			loreLine("Set the sound with the Data Handler", "dark_gray"),
		)
	}

	const val DEFAULT_SOUND = "minecraft:entity.parrot.ambient"
	const val DEFAULT_INTERVAL = 20
	const val MIN_INTERVAL = 20
	const val MAX_INTERVAL = 6000
	const val DEFAULT_RANGE = 16
	const val MAX_RANGE = 32
	/** Technical only (ra.core.Admin): a player selector's `distance` takes any range. */
	const val ADMIN_MAX_RANGE = Admin.WORLD
	/** Percent. 10,000 % carries 1,600 blocks: past anything a player could still be in range of. */
	const val ADMIN_MAX_VOLUME = 10_000

	private val look = block.fn("look")
	private val play = block.fn("play")
	private val playArgs = block.fn("play_args")

	private const val T = Obj.TEMP
	private const val NOW = "#pb.now"
	private const val ARGS = "storage ra:temp parrot"

	fun Ra.registerParrotBox() {
		block(block)
		properties(block) {
			text("sound", TextFormat.ID, default = DEFAULT_SOUND)
			number("interval", min = MIN_INTERVAL, max = MAX_INTERVAL, adminMin = 1, default = DEFAULT_INTERVAL)
			number("range", min = 1, max = MAX_RANGE, adminMax = ADMIN_MAX_RANGE, default = DEFAULT_RANGE)
			number("volume", min = 10, max = 100, adminMin = 1, adminMax = ADMIN_MAX_VOLUME, default = 100)
			// /playsound takes 0 to 2; the game plays anything under 0.5 at 0.5.
			number("pitch", min = 50, max = 200, adminMin = 50, adminMax = 200, default = 100)
		}
		pack.blockRegisterMessage(block)
		pack.define(block.give) { raw("give @s ${item.giveArg()}") }
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.NOTE_BLOCK)) {
			pattern("CFC", "CNC", "CRC")
			key("C", Items.COPPER_INGOT)
			key("F", Items.FEATHER)
			key("N", Items.NOTE_BLOCK)
			key("R", Items.REDSTONE)
		}

		// As the bat, at the block.
		pack.define(block.handlePlacement) {
			placementGuard(block, checkExisting = false)
			placeBlock(block)
			setOnNew(block, "data.properties", """{sound:"$DEFAULT_SOUND",interval:$DEFAULT_INTERVAL,range:$DEFAULT_RANGE,volume:100,pitch:100}""")
			setOnNew(block, "data.status", """{state:"silent"}""")
			raw("scoreboard players set ${block.newMarkerSel()} ${Obj.COOLDOWN} 0")
			finishPlacement(block)
		}

		// As the marker, at it, with $NOW set: the next sound's time, then the sound.
		pack.define(play) {
			readCappedProperty("interval", default = DEFAULT_INTERVAL, min = 1, adminMax = Admin.NUMBER_CAP)
			raw("scoreboard players operation @s ${Obj.COOLDOWN} = $NOW $T")
			raw("scoreboard players operation @s ${Obj.COOLDOWN} += #prop $T")
			raw("data modify $ARGS set value {}")
			raw("data modify $ARGS.sound set from entity @s data.properties.sound")
			raw("execute unless data $ARGS.sound run data modify $ARGS.sound set value \"$DEFAULT_SOUND\"")
			readCappedProperty("range", default = DEFAULT_RANGE, min = 1, adminMax = ADMIN_MAX_RANGE)
			raw("execute store result $ARGS.range int 1 run scoreboard players get #prop $T")
			readCappedProperty("volume", default = 100, min = 1, adminMax = ADMIN_MAX_VOLUME)
			raw("execute store result $ARGS.vol double 0.01 run scoreboard players get #prop $T")
			// Players further than the sound carries, but in range, hear it at a quarter.
			raw("execute store result $ARGS.min double 0.0025 run scoreboard players get #prop $T")
			readCappedProperty("pitch", default = 100, min = 50, adminMax = 200)
			raw("execute store result $ARGS.pitch double 0.01 run scoreboard players get #prop $T")
			raw("function ${playArgs.asId()} with $ARGS")
		}
		// Macro {sound, range, vol, min, pitch}: the sound is an ID-format property (one bare word),
		// the others numbers written just above.
		pack.define(playArgs) {
			raw("\$playsound \$(sound) record @a[distance=..\$(range)] ~ ~ ~ \$(vol) \$(pitch) \$(min)")
		}

		pack.define(block.goggles) {
			gogglesHeader(block, nameY = 1.0)
			raw("""execute if block ~ ~ ~ $PHYSICAL[powered=true] run data modify entity @s data.status.state set value "playing"""")
			raw("""execute unless block ~ ~ ~ $PHYSICAL[powered=true] run data modify entity @s data.status.state set value "silent"""")
			stackedPropLine("sound", "Sound: ", "aqua")
			stackedStatusLine("state", "State: ", "green")
			stackedPropLine("interval", "Every: ", "gray", suffix = "t")
			stackedPropLine("range", "Range: ", "gray")
			stackedPropLine("volume", "Volume: ", "gray", suffix = "%")
			stackedPropLine("pitch", "Pitch: ", "gray", suffix = "%")
		}

		val onBreak = pack.blockOnBreak(block, drop = { dropItem(item) }, sound = "minecraft:block.copper.break", cloud = true)

		// Every tick, as each marker: one block test when idle; the sound when powered and due.
		pack.define(look) {
			raw("execute unless block ~ ~ ~ $PHYSICAL run return run function ${onBreak.asId()}")
			raw("execute if block ~ ~ ~ $PHYSICAL[powered=true] unless score @s ${Obj.COOLDOWN} > $NOW $T run function ${play.asId()}")
		}
		pack.define(block.tick) {
			raw("execute unless entity ${block.markerSel("limit=1")} run return 0")
			raw("execute store result score $NOW $T run time query gametime")
			raw("execute as ${block.markerSel()} at @s run function ${look.asId()}")
		}
	}
}
