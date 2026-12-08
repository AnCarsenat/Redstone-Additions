package ra.modules.wires.signal

import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.kill
import io.github.ayfri.kore.commands.tag
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.utils.toSnbt
import ra.api.RaLib
import ra.core.Admin
import ra.core.Admin.readCappedProperty
import ra.core.Ns
import ra.core.PackPart
import ra.core.Ra
import ra.core.WrenchCycle
import ra.core.block.WRENCH_READOUT
import ra.core.block.dataLine
import ra.core.block.gogglesHeader
import ra.core.block.killVanillaDrop
import ra.core.block.propLine
import ra.core.block.readProperty
import ra.core.block.soundListenersSel
import ra.core.block.targetPowerFill
import ra.core.define
import ra.core.executeRun
import ra.core.raw
import ra.core.ref
import ra.modules.wires.WiresBlocks
import ra.modules.wires.WiresBlocks.stackNbt
import ra.modules.wires.common.Common
import ra.modules.wires.common.SIGNAL
import ra.modules.wires.common.conduitCore
import ra.modules.wires.common.conduitLinks
import ra.core.Obj
import ra.lib.redstone.Side
import kotlin.math.sqrt

/**
 * Signal networks (#47): redstone signals carried over any distance, without decay.
 *
 * Three blocks on the transport engine's `signal` class (Transport.init): the **Signal Cable**
 * (connects, holds nothing), the **Signal Writer** (puts the redstone level reaching it on its
 * network) and the **Signal Reader** (gives the network's level out as redstone). The engine only
 * groups them; there are no contents, so a signal network has capacity 0 and nothing to carry
 * across a split or a merge.
 *
 * A WRITTEN SIGNAL LASTS. A Writer with a redstone input writes its level (1-15) with an expiry:
 * now + its `duration` (ticks, default [DEFAULT_DURATION]). It writes again every tick its input
 * stays on, so a held input keeps the signal alive and the signal outlives the input by
 * `duration`. The write lives on the Writer's marker (`ra.sig.lvl`, `ra.sig.until`), not on the
 * network record: several Writers each keep their own, and the network's level is the strongest
 * live one (the same rule dust follows where two lines meet). When the strongest expires, the next
 * one still live takes over, which a single value per network could not do.
 *
 * NO REBUILD HOOK. A Reader works its level out from the live Writers sharing its `ra.tr.net`
 * every tick a signal is live, so the tick after a rebuild's commit already reads the new layout:
 * a split cuts a Reader off from a Writer, a merge joins them. With no live signal every Reader is
 * at 0 already and a rebuild changes nothing. A Reader left above 0 (its chunk unloaded while the
 * signal ended, a `/reload`) keeps the pass running until it has been set back to 0.
 *
 * COST. Writers are polled every tick for their input, like a logic gate: the cheap any-side test
 * (`ra_lib:redstone/any`), and the full level read only when it finds something. Expiry and the
 * Readers run only while a Writer holds a live signal or a Reader is still above 0, so an idle
 * signal network costs one input test per Writer a tick. A Reader costs one test per live Writer.
 *
 * TIME. The expiry is compared as `until - now`, never `until <= now`: the scoreboard wraps at
 * 2^31, so with an admin's huge duration in an old world `until` may wrap negative while the
 * difference stays right.
 *
 * DIRECTION (#227). The Writer and the Reader are placed facing the player, like a dispenser, and
 * the face that looks at the player is their redstone face: the Writer reads redstone there only
 * (`ra_lib:redstone/side` on that one side), and the Reader's arrows point out of it. The marker
 * carries the facing (`ra.facing`, 0-5 in ra_lib:placement's order, and `data.status.facing`).
 * Their look ([drawDirection]): a red plate on the redstone face and an arrow on each of the four
 * faces around it, pointing the way the signal goes (into the block for a Writer, out of it for a
 * Reader). The arrows are item displays of `minecraft:arrow`, turned by a matrix worked out here.
 *
 * OUTPUT. The Reader is a target block, like the Network Gauge: its `power` state is the level it
 * gives every neighbour, so dust beside it carries exactly that level and a comparator reads it.
 * A target is not a source the pack's redstone readers know, so a Reader next to a Writer does not
 * feed it back; dust run from a Reader into a Writer on the same network does, and holds the
 * signal on as a vanilla latch would.
 *
 * OUT OF VIEW. Only loaded Writers are seen. A Writer that comes back into view after its signal
 * should have ended compares the game time and expires at once.
 */
object SignalNetwork : PackPart {
	const val CABLE = "signal_cable"
	const val WRITER = "signal_writer"
	const val READER = "signal_reader"

	/** The Writer's block: waxed, so it never oxidises into another id the break check would miss. */
	const val WRITER_BLOCK = "minecraft:waxed_oxidized_copper"

	const val DEFAULT_DURATION = 20
	/** The players' longest duration: a minute. */
	const val MAX_DURATION = 1200

	/** The wrench's steps, in ticks. */
	private val STEPS = listOf(2, 5, 10, 20, 40, 100, 200, 600, 1200)

	/** Per Writer: the level it holds on its network (0 none). Per Reader: the level it gives out. */
	const val LVL = "ra.sig.lvl"
	/** Per Writer: the game time its signal ends at. */
	const val UNTIL = "ra.sig.until"

	private const val T = "ra.wires.tmp"

	val tick = ref(Ns.WIRES, "signal/tick")
	private val write = ref(Ns.WIRES, "signal/write")
	private val writeOn = ref(Ns.WIRES, "signal/write_on")
	private val update = ref(Ns.WIRES, "signal/update")
	private val read = ref(Ns.WIRES, "signal/read")
	private val output = ref(Ns.WIRES, "signal/output")
	private val netLevel = ref(Ns.WIRES, "signal/net_level")
	private val cycleDuration = ref(Ns.WIRES, "blocks/$WRITER/cycle_duration")
	val updateDisplays = ref(Ns.WIRES, "common/update_signal_displays")

	val cableGoggles = ref(Ns.WIRES, "blocks/$CABLE/goggles")
	val writerGoggles = ref(Ns.WIRES, "blocks/$WRITER/goggles")
	val readerGoggles = ref(Ns.WIRES, "blocks/$READER/goggles")
	private val cableBreak = ref(Ns.WIRES, "blocks/$CABLE/on_break")
	private val writerBreak = ref(Ns.WIRES, "blocks/$WRITER/on_break")
	private val readerBreak = ref(Ns.WIRES, "blocks/$READER/on_break")

	/** Tag on the Writer's and Reader's direction displays. */
	const val DIR_DISPLAY = "ra.wires.signal_dir"

	/** ra_lib:placement's facing order, with each one's unit vector. */
	private val FACINGS = listOf(
		"down" to intArrayOf(0, -1, 0), "up" to intArrayOf(0, 1, 0),
		"north" to intArrayOf(0, 0, -1), "south" to intArrayOf(0, 0, 1),
		"west" to intArrayOf(-1, 0, 0), "east" to intArrayOf(1, 0, 0),
	)

	private val writerInput = ref(Ns.WIRES, "blocks/$WRITER/input")
	private fun drawFn(id: String, facing: String) = ref(Ns.WIRES, "blocks/$id/draw_$facing")
	private fun drawAny(id: String) = ref(Ns.WIRES, "blocks/$id/draw")

	private fun sel(id: String, extra: String = "") = "@e[type=marker,tag=ra.custom_block.$id$extra]"
	private val liveWriter = sel(WRITER, ",scores={$LVL=1..},limit=1")
	private val litReader = sel(READER, ",scores={$LVL=1..},limit=1")

	/** In the module load. */
	fun Function.objectives() {
		raw("scoreboard objectives add $LVL dummy")
		raw("scoreboard objectives add $UNTIL dummy")
	}

	override fun Ra.register() {
		properties(CABLE) {}
		properties(READER) {}
		properties(WRITER) {
			// Ticks a written signal stays on the network after the Writer last saw its input.
			number("duration", min = 1, max = MAX_DURATION, default = DEFAULT_DURATION)
		}
		wrenchCycle(WRITER, WrenchCycle("Duration", "duration", cycleDuration))

		// Every tick, from ra_wires:tick.
		pack.define(tick) {
			raw("execute as ${sel(CABLE)} at @s if block ~ ~ ~ conduit[waterlogged=true] run setblock ~ ~ ~ conduit[waterlogged=false]")
			executeRun("as ${sel(CABLE)} at @s if block ~ ~ ~ conduit unless entity @e[type=block_display,tag=${SIGNAL.display}.center,distance=..0.6,limit=1]", Common.updateModelLocalAndNeighbors)
			executeRun("as ${sel(CABLE)} at @s unless block ~ ~ ~ conduit", cableBreak)
			executeRun("as ${sel(WRITER)} at @s unless block ~ ~ ~ $WRITER_BLOCK", writerBreak)
			executeRun("as ${sel(READER)} at @s unless block ~ ~ ~ minecraft:target", readerBreak)
			// The direction look, drawn the first tick a Writer or Reader has none (placement, a /kill).
			for (id in listOf(WRITER, READER))
				executeRun("as ${sel(id)} at @s unless entity @e[type=item_display,tag=$DIR_DISPLAY,distance=..0.7,limit=1]", drawAny(id))

			raw("execute unless entity ${sel(WRITER, ",limit=1")} unless entity $litReader run return 0")
			raw("execute store result score #sig.now $T run time query gametime")
			executeRun("as ${sel(WRITER)} at @s", write)
			raw("execute if entity $liveWriter run return run function ${update.asId()}")
			raw("execute if entity $litReader run function ${update.asId()}")
		}

		// As a Writer, at it: write while the input is on, then expire.
		pack.define(write) {
			raw("execute store result score #sig.in $T run function ${writerInput.asId()}")
			raw("execute if score #sig.in $T matches 1.. run function ${writeOn.asId()}")
			raw("scoreboard players operation #sig.left $T = @s $UNTIL")
			raw("scoreboard players operation #sig.left $T -= #sig.now $T")
			raw("execute if score @s $LVL matches 1.. if score #sig.left $T matches ..0 run scoreboard players set @s $LVL 0")
		}

		// As a Writer with an input: its level (detect reads 16 for a block of redstone) and a new expiry.
		pack.define(writeOn) {
			raw("scoreboard players operation @s $LVL = #sig.in $T")
			raw("execute if score @s $LVL matches 16.. run scoreboard players set @s $LVL 15")
			readCappedProperty("duration", default = DEFAULT_DURATION, min = 1, adminMax = Admin.NUMBER_CAP)
			raw("scoreboard players operation @s $UNTIL = #sig.now $T")
			raw("scoreboard players operation @s $UNTIL += #prop ra.temp")
		}

		// As a Writer: the level reaching its redstone face (16 for a block of redstone), 0 for none.
		pack.define(writerInput) {
			FACINGS.forEachIndexed { i, (name, _) ->
				val side = Side.valueOf(name.uppercase())
				raw("execute if score @s ${Obj.FACING} matches $i run return run function ${RaLib.Redstone.side.asId()} ${side.args().toSnbt()}")
			}
			raw("return 0")
		}

		for (id in listOf(WRITER, READER)) {
			val inward = id == WRITER
			val plate = if (inward) "minecraft:redstone_block" else "minecraft:redstone_lamp"
			FACINGS.forEach { (name, f) -> pack.define(drawFn(id, name)) { drawDirection(f, inward, plate) } }
			pack.define(drawAny(id)) {
				raw("kill @e[type=item_display,tag=$DIR_DISPLAY,distance=..0.7]")
				raw("kill @e[type=block_display,tag=$DIR_DISPLAY,distance=..0.7]")
				FACINGS.forEachIndexed { i, (name, _) -> raw("execute if score @s ${Obj.FACING} matches $i run return run function ${drawFn(id, name).asId()}") }
			}
		}

		pack.define(update) {
			executeRun("as ${sel(READER)} at @s", read)
		}

		// As a Reader, at it: its network's level onto its target, when it changed.
		pack.define(read) {
			raw("scoreboard players set #sig.lvl $T 0")
			raw("execute if score @s ra.tr.net matches 1.. run function ${netLevel.asId()}")
			raw("execute if score @s $LVL = #sig.lvl $T run return 0")
			raw("scoreboard players operation @s $LVL = #sig.lvl $T")
			raw("execute store result storage ra:wires sig.level int 1 run scoreboard players get #sig.lvl $T")
			raw("function ${output.asId()} with storage ra:wires sig")
		}

		// Macro {level}: only ever the integer stored just before the call.
		pack.define(output) { raw("\$" + targetPowerFill(0, "\$(level)")) }

		// As a node with a network: #sig.lvl = the strongest live Writer on that network.
		pack.define(netLevel) {
			raw("scoreboard players operation #sig.net $T = @s ra.tr.net")
			raw("execute as ${sel(WRITER, ",scores={$LVL=1..}")} if score @s ra.tr.net = #sig.net $T run scoreboard players operation #sig.lvl $T > @s $LVL")
		}

		// Shift+RMB with the Wrench: the next step; an admin's duration stays. As the marker, at it.
		pack.define(cycleDuration) {
			readProperty("duration", default = DEFAULT_DURATION, min = 1)
			raw("""execute unless score #prop ra.temp matches 1..$MAX_DURATION run return run tellraw $WRENCH_READOUT [{text:"[Wrench] ",color:"gold"},{text:"Set by an admin; change it with the Data Handler.",color:"gray"}]""")
			raw("scoreboard players set #sig.d $T ${STEPS.first()}")
			// The first step above the current value; past the last, back to the first.
			for (s in STEPS.reversed()) raw("execute if score #prop ra.temp matches ..${s - 1} run scoreboard players set #sig.d $T $s")
			raw("execute if score #prop ra.temp matches ${STEPS.last()}.. run scoreboard players set #sig.d $T ${STEPS.first()}")
			raw("execute store result entity @s data.properties.duration int 1 run scoreboard players get #sig.d $T")
			raw("""tellraw $WRENCH_READOUT [{text:"[Wrench] ",color:"gold"},{text:"Signal duration: ",color:"gray"},{nbt:"data.properties.duration",entity:"@s",color:"aqua"},{text:" ticks",color:"aqua"}]""")
			raw("playsound minecraft:block.lever.click block ${soundListenersSel(10)} ~ ~ ~ 0.6 1.4")
		}

		// The cable's look: a thin redstone core and a link to each signal block beside it.
		pack.define(updateDisplays) {
			raw("kill @e[type=block_display,tag=${SIGNAL.display},distance=..0.9]")
			raw("execute unless block ~ ~ ~ conduit run return 0")
			conduitCore(SIGNAL)
			conduitLinks(SIGNAL)
		}

		pack.define(cableGoggles) {
			gogglesHeader("Signal Cable", nameY = 1.0)
			networkStatus()
			dataLine("level", "Signal: ", "red", y = 0.8)
			dataLine("network", "Network: ", "aqua", y = 0.6)
		}

		pack.define(readerGoggles) {
			gogglesHeader("Signal Reader", nameY = 1.0)
			networkStatus()
			dataLine("facing", "Output face: ", "gray", y = 0.4)
			dataLine("level", "Output: ", "red", y = 0.8)
			dataLine("network", "Network: ", "aqua", y = 0.6)
		}

		pack.define(writerGoggles) {
			gogglesHeader("Signal Writer", nameY = 1.0)
			raw("execute store result entity @s data.status.network int 1 run scoreboard players get @s ra.tr.net")
			raw("scoreboard players set #sig.w $T 0")
			raw("execute store result score #sig.now2 $T run time query gametime")
			raw("scoreboard players operation #sig.left $T = @s $UNTIL")
			raw("scoreboard players operation #sig.left $T -= #sig.now2 $T")
			raw("execute if score @s $LVL matches 1.. if score #sig.left $T matches 1.. run scoreboard players operation #sig.w $T = @s $LVL")
			raw("execute unless score #sig.w $T matches 1.. run scoreboard players set #sig.left $T 0")
			raw("execute store result entity @s data.status.level int 1 run scoreboard players get #sig.w $T")
			raw("execute store result entity @s data.status.left int 1 run scoreboard players get #sig.left $T")
			dataLine("level", "Writing: ", "red", y = 0.8)
			dataLine("left", "Left: ", "gray", y = 0.7, suffix = " ticks")
			propLine("duration", "Duration: ", "aqua", y = 0.6, suffix = " ticks")
			dataLine("network", "Network: ", "aqua", y = 0.4)
			dataLine("facing", "Input face: ", "gray", y = 0.3)
		}

		pack.define(cableBreak) {
			raw("kill @e[type=block_display,tag=${SIGNAL.display},distance=..0.9]")
			leaveAndRedraw()
			killVanillaDrop("minecraft:conduit")
			dropItem(CABLE)
		}
		pack.define(writerBreak) {
			killDirection()
			leaveAndRedraw()
			killVanillaDrop(WRITER_BLOCK)
			dropItem(WRITER)
		}
		pack.define(readerBreak) {
			killDirection()
			leaveAndRedraw()
			killVanillaDrop("minecraft:target")
			dropItem(READER)
		}
	}

	private fun Function.killDirection() {
		raw("kill @e[type=item_display,tag=$DIR_DISPLAY,distance=..0.7]")
		raw("kill @e[type=block_display,tag=$DIR_DISPLAY,distance=..0.7]")
	}

	private fun fmt(v: Double): String {
		val r = Math.round(v * 10000) / 10000.0
		return (if (r == 0.0) "0" else r.toString()) + "f"
	}

	/**
	 * The look of a Writer or Reader facing [f], at the block centre: a [plate] on the redstone face,
	 * and on each of the four faces around it a flat arrow pointing along the face, into the block
	 * ([inward], a Writer) or out of it (a Reader).
	 *
	 * The arrow item's picture points up and right, along (1,1)/sqrt 2 in the display's XY plane, and
	 * the picture faces +Z. A rotation R takes that diagonal to the signal's direction d, the other
	 * diagonal (-1,1)/sqrt 2 to w = n x d, and +Z to the face normal n; scaled by [ARROW_SCALE] and
	 * moved out onto the face, it is the display's transformation as a row-major 4x4 matrix.
	 */
	private fun Function.drawDirection(f: IntArray, inward: Boolean, plate: String) {
		val d = DoubleArray(3) { (if (inward) -f[it] else f[it]).toDouble() }
		// The plate: 0.5 x 0.5, 0.03 thick, just outside the redstone face.
		val tr = DoubleArray(3) { if (f[it] == 0) -0.25 else if (f[it] > 0) 0.5 else -0.53 }
		val sc = DoubleArray(3) { if (f[it] == 0) 0.5 else 0.03 }
		raw("execute align xyz positioned ~0.5 ~0.5 ~0.5 run summon block_display ~ ~ ~ {Tags:[\"ra\",\"$DIR_DISPLAY\"],block_state:{id:\"$plate\"}," +
			"transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[${tr.joinToString(",") { fmt(it) }}],scale:[${sc.joinToString(",") { fmt(it) }}]}}")
		val k = 1 / sqrt(2.0)
		val u = doubleArrayOf(k, k, 0.0)
		val v = doubleArrayOf(-k, k, 0.0)
		val z = doubleArrayOf(0.0, 0.0, 1.0)
		for (axis in 0..2) for (sign in intArrayOf(1, -1)) {
			if (f[axis] != 0) continue
			val n = DoubleArray(3) { if (it == axis) sign.toDouble() else 0.0 }
			val w = doubleArrayOf(n[1] * d[2] - n[2] * d[1], n[2] * d[0] - n[0] * d[2], n[0] * d[1] - n[1] * d[0])
			// R = [d w n] * [u v z]^T, then scaled, then moved 0.51 out along n.
			val m = Array(3) { r -> DoubleArray(3) { c -> (d[r] * u[c] + w[r] * v[c] + n[r] * z[c]) * ARROW_SCALE } }
			val t = DoubleArray(3) { n[it] * 0.51 }
			val rows = (0..2).flatMap { r -> listOf(m[r][0], m[r][1], m[r][2], t[r]) } + listOf(0.0, 0.0, 0.0, 1.0)
			raw("execute align xyz positioned ~0.5 ~0.5 ~0.5 run summon item_display ~ ~ ~ {Tags:[\"ra\",\"$DIR_DISPLAY\"],item:{id:\"minecraft:arrow\",count:1}," +
				"transformation:[${rows.joinToString(",") { fmt(it) }}]}")
		}
	}

	private const val ARROW_SCALE = 0.5

	/** As a cable or Reader: `data.status.network` and `level`, the network's level now. */
	private fun Function.networkStatus() {
		raw("scoreboard players set #sig.lvl $T 0")
		raw("execute if score @s ra.tr.net matches 1.. run function ${netLevel.asId()}")
		raw("execute store result entity @s data.status.level int 1 run scoreboard players get #sig.lvl $T")
		raw("execute store result entity @s data.status.network int 1 run scoreboard players get @s ra.tr.net")
	}

	/**
	 * Stop advertising this node before the neighbours redraw (they look for node tags), leave the
	 * network, redraw. As the marker, at it.
	 */
	private fun Function.leaveAndRedraw() {
		tag(self()) { remove(SIGNAL.node) }
		tag(self()) { remove("ra.wires.node") }
		function(RaLib.Transport.Net.leave)
		function(Common.updateModelLocalAndNeighbors)
	}

	/** The block's egg where it stood, then the marker goes. */
	private fun Function.dropItem(id: String) {
		raw("summon item ~ ~ ~ {Item:${WiresBlocks.items.first { it.block.id == id }.stackNbt().toSnbt()}}")
		kill(self())
	}
}
