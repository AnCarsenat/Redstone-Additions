package ra.modules.audio

import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.Blocks
import io.github.ayfri.kore.generated.Items
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.Tag
import ra.core.block.BreakTest
import ra.core.block.CustomBlock
import ra.core.block.STONE_BREAK_SOUND
import ra.core.block.Unlock
import ra.core.block.blockOnBreak
import ra.core.block.blockTick
import ra.core.block.dataLine
import ra.core.block.dropItem
import ra.core.block.finishPlacement
import ra.core.block.forEachMarker
import ra.core.block.gogglesHeader
import ra.core.block.newMarkerSel
import ra.core.block.particleViewersSel
import ra.core.block.placeBlock
import ra.core.block.placementGuard
import ra.core.block.propLine
import ra.core.block.recipeResult
import ra.core.block.shapedRecipe
import ra.core.blockRegisterMessage
import ra.core.define
import ra.core.item.loreItem
import ra.core.item.loreLine
import ra.core.raw
import ra.modules.gates.FacingStepper.defineStepInputs
import ra.modules.gates.FacingStepper.stepOnEdges
import kotlin.math.pow

/**
 * Note Sequencer: the Sequencer's track, made of chords. Each pulse plays the next 2x2 square of
 * note blocks on the floor in front of it (#99, built on the Sequencer's track, #128).
 *
 * - Facing: horizontal, the way the player looks when placing it (the front faces the player).
 *   The marker carries the facing and a rotation, so `^ ^ ^k` is k blocks in front and `^1 ^ ^k`
 *   one to the block's left, which is the right of a player looking at its front.
 * - Track: slice k (a chord) is the 2x2 square 2k-1 and 2k blocks in front, on the axis and one to
 *   that side, at the block's height. Every note block in it plays, with its own note and
 *   instrument (the block under it, as in vanilla): up to four notes at once. Any other block is
 *   silent, so a slice with no note block is a rest; the track ends at the first slice that is
 *   all air, at most [MAX_STEPS] slices.
 * - Input and reset: as the Sequencer ([FacingStepper]): back, sides or bottom step, the top resets.
 *
 * SOUND. A note block is not played by the game (that needs a redstone update next to each one);
 * its state is read and the same sound is played at it with `playsound`, as vanilla does:
 * `block.note_block.<instrument>`, category record, volume 3, pitch 2^((note-12)/12), with the note
 * particle for players who have block particles on. A mob head on top plays its head's sound,
 * unpitched; a player head with its own sound (`custom_head`) is silent.
 *
 * COST. Idle: the side reads every stepping gate pays. An edge: one track scan (at most 60 block
 * tests) and, per note block of the slice, at most 25 + 32 state tests.
 */
object NoteSequencer {
	const val PHYSICAL = "minecraft:chiseled_quartz_block"
	val block = CustomBlock(Ns.AUDIO, "note_sequencer", "Note Sequencer", model = PHYSICAL, dirType = 3)
	val item = block.loreItem {
		lore(
			loreLine("Each pulse plays the next 2x2 square", "gray"),
			loreLine("of note blocks in front of it: a chord", "gray"),
			loreLine("Top: reset", "dark_gray"),
		)
	}

	private val process = block.fn("process")
	private val advance = block.fn("advance")
	private val reset = block.fn("reset")
	private val measure = block.fn("measure")
	private val trackLength = block.fn("track_length")
	private val playSlice = block.fn("play_slice")
	private val playCell = block.fn("play_cell")
	private val readNote = block.fn("read_note")
	private val readInstrument = block.fn("read_instrument")
	private val sound = block.fn("sound")
	private val orient = block.fn("orient")

	const val MAX_STEPS = 15
	private const val T = Obj.TEMP
	private const val N = "#ns.n"
	private const val S = "#ns.s"
	private const val F = "#ns.f"

	/** Tonal instruments: `block.note_block.<name>`, pitched by the note. */
	private val TONAL = listOf(
		"harp", "basedrum", "snare", "hat", "bass", "flute", "bell", "guitar", "chime", "xylophone",
		"iron_xylophone", "cow_bell", "didgeridoo", "bit", "banjo", "pling",
		"trumpet", "trumpet_exposed", "trumpet_oxidized", "trumpet_weathered",
	)

	/** Mob heads on top: instrument state -> sound, played unpitched. */
	private val HEADS = listOf(
		"zombie" to "imitate.zombie", "skeleton" to "imitate.skeleton", "creeper" to "imitate.creeper",
		"dragon" to "imitate.ender_dragon", "wither_skeleton" to "imitate.wither_skeleton", "piglin" to "imitate.piglin",
	)

	/** Horizontal facings by placer yaw: ra.facing, yaw range, name, marker rotation. */
	private val FACINGS = listOf(
		Triple(2, "-45..45", "north" to "[180f,0f]"),
		Triple(5, "46..135", "east" to "[-90f,0f]"),
		Triple(4, "-135..-46", "west" to "[90f,0f]"),
	)

	fun Ra.registerNoteSequencer() {
		block(block)
		properties(block) {
			number("step", min = 0, max = MAX_STEPS, readonly = true, default = 0)
		}
		pack.blockRegisterMessage(block)
		pack.define(block.give) { raw("give @s ${item.giveArg()}") }
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.NOTE_BLOCK)) {
			pattern("NNN", "RCR", "QQQ")
			key("N", Items.NOTE_BLOCK)
			key("R", Items.REPEATER)
			key("C", Items.COMPARATOR)
			key("Q", Items.QUARTZ_BLOCK)
		}

		// As the bat, at the block.
		pack.define(block.handlePlacement) {
			placementGuard(block, checkExisting = false)
			placeBlock(block)
			val m = block.newMarkerSel()
			raw("data modify entity $m data.properties set value {step:0}")
			raw("execute as $m at @s run function ${orient.asId()}")
			raw("execute as $m at @s run function ${measure.asId()}")
			finishPlacement(block)
		}
		// Horizontal only: a 2x2 floor square has no meaning on a vertical track. As the new marker.
		pack.define(orient) {
			// The same player ra_lib:placement/place read the yaw of.
			val placer = "@p[tag=${Tag.PLACER}]"
			raw("scoreboard players set $F $T 3")
			for ((f, yaw, _) in FACINGS) raw("execute if score $placer ${Obj.YAW} matches $yaw run scoreboard players set $F $T $f")
			raw("scoreboard players operation @s ${Obj.FACING} = $F $T")
			raw("data modify entity @s Rotation set value [0f,0f]")
			raw("data modify entity @s data.status.facing set value \"south\"")
			for ((f, _, nr) in FACINGS) {
				raw("execute if score $F $T matches $f run data modify entity @s Rotation set value ${nr.second}")
				raw("execute if score $F $T matches $f run data modify entity @s data.status.facing set value \"${nr.first}\"")
			}
		}

		defineStepInputs(block)
		pack.define(process) { stepOnEdges(block, reset.asId(), advance.asId()) }
		pack.define(reset) { raw("data modify entity @s data.properties.step set value 0") }
		pack.define(trackLength) {
			for (k in 1..MAX_STEPS) {
				val a = 2 * k - 1
				val b = 2 * k
				raw("execute if block ^ ^ ^$a #minecraft:air if block ^1 ^ ^$a #minecraft:air if block ^ ^ ^$b #minecraft:air if block ^1 ^ ^$b #minecraft:air run return ${k - 1}")
			}
			raw("return $MAX_STEPS")
		}
		// #ns.s = the slice count, also in data.status.steps. As the marker, at it.
		pack.define(measure) {
			raw("execute store result score $S $T run function ${trackLength.asId()}")
			raw("execute store result entity @s data.status.steps int 1 run scoreboard players get $S $T")
		}
		pack.define(advance) {
			raw("function ${measure.asId()}")
			raw("execute if score $S $T matches 0 run return 0")
			raw("execute store result score $N $T run data get entity @s data.properties.step")
			raw("scoreboard players add $N $T 1")
			raw("execute if score $N $T > $S $T run scoreboard players set $N $T 1")
			raw("execute store result entity @s data.properties.step int 1 run scoreboard players get $N $T")
			// The slice's two rows: 2k-1 and 2k blocks in front.
			raw("scoreboard players operation #ns.b $T = $N $T")
			raw("scoreboard players operation #ns.b $T += $N $T")
			raw("execute store result storage ra:temp ns.b int 1 run scoreboard players get #ns.b $T")
			raw("execute store result storage ra:temp ns.a int 1 run scoreboard players remove #ns.b $T 1")
			raw("function ${playSlice.asId()} with storage ra:temp ns")
		}
		// Macro {a, b}: integers from the scores above.
		pack.define(playSlice) {
			for ((x, z) in listOf("" to "a", "1" to "a", "" to "b", "1" to "b"))
				raw("\$execute positioned ^$x ^ ^\$($z) if block ~ ~ ~ minecraft:note_block run function ${playCell.asId()}")
		}
		// At one note block of the slice.
		pack.define(playCell) {
			raw("function ${readNote.asId()}")
			raw("execute if function ${readInstrument.asId()} run function ${sound.asId()} with storage ra:temp ns")
		}
		// ra:temp ns.pitch and ns.color from the note (0-24).
		pack.define(readNote) {
			for (n in 0..24) {
				val pitch = "%.4f".format(java.util.Locale.ROOT, 2.0.pow((n - 12) / 12.0))
				val color = "%.4f".format(java.util.Locale.ROOT, n / 24.0)
				raw("execute if block ~ ~ ~ minecraft:note_block[note=$n] run return run data modify storage ra:temp ns merge value {pitch:\"$pitch\",color:\"$color\"}")
			}
		}
		// ra:temp ns.sound from the instrument; returns 0 for a head with its own sound (silent).
		pack.define(readInstrument) {
			for (i in TONAL)
				raw("execute if block ~ ~ ~ minecraft:note_block[instrument=$i] run return run data modify storage ra:temp ns.sound set value \"$i\"")
			for ((i, snd) in HEADS) {
				raw("execute if block ~ ~ ~ minecraft:note_block[instrument=$i] run data modify storage ra:temp ns merge value {sound:\"$snd\",pitch:\"1\"}")
				raw("execute if block ~ ~ ~ minecraft:note_block[instrument=$i] run return 1")
			}
			raw("return 0")
		}
		// Macro {sound, pitch, color}: strings the pack wrote above (inserted as written), never player text.
		pack.define(sound) {
			raw("\$playsound minecraft:block.note_block.\$(sound) record @a[distance=..48] ~ ~ ~ 3 \$(pitch)")
			raw("\$particle minecraft:note ~ ~0.7 ~ \$(color) 0 0 1 0 normal ${particleViewersSel()}")
		}

		pack.define(block.goggles) {
			gogglesHeader(block, nameY = 1.0)
			propLine("step", "Chord: ", "aqua", y = 0.8)
			dataLine("steps", "Chords: ", "aqua", y = 0.6)
			dataLine("facing", "Facing: ", "gray", y = 0.4)
		}

		val onBreak = pack.blockOnBreak(block, drop = { dropItem(item) }, sound = STONE_BREAK_SOUND, cloud = true)
		pack.blockTick(block, onBreak, BreakTest.NotBlock(Blocks.CHISELED_QUARTZ_BLOCK)) { forEachMarker(block, process) }
	}
}
