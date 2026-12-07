package ra.multiblocklib.spec

import io.github.ayfri.kore.functions.Function
import ra.api.MultiblockLib
import ra.api.MultiblockSpec
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.define
import ra.core.hook
import ra.core.raw
import ra.core.ref
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Telling a player which structure they are building (#78): how much of each compiled structure
 * stands around a base, and ghost blocks where the rest goes.
 *
 * Everything is generated from the specs, per structure and facing, with no macro: the same
 * rotated block lists as the predicates and the debug report. Nothing here runs on its own except
 * [MultiblockLib.Ghost.tick], and that only while ghosts are out (30 seconds after a click).
 *
 * The base's own position (0, 0, 0) is never counted or drawn: the player has just used the wrench
 * on it, so it is always there, and counting it would make a structure that includes it (the Rock
 * Metallic Drill) look a quarter built on a bare base.
 *
 * Show codes, the number a wrench button carries: spec index * 5 + facing index + 1 for one
 * facing ([code]), spec index * 5 + 5 for "its best facing, else the way the player looks"
 * ([autoCode]). The spec index is the order specs were registered in; a /reload with a different
 * list can only make an old button name another structure, and the wrench stamps its buttons so
 * an old message is refused anyway.
 */
internal object Closest {
	private const val T = Obj.TEMP
	private const val N = "#mbc.cnt"
	private const val R = "#mbc.r"
	private const val TOT = "#mbc.t"
	private const val K1000 = "#mbc.k1000"
	private const val GHOSTED = "#mbc.g"
	private const val NOW = "#mbc.now"
	/** On `ra.mb_timer`: ticks until the latest ghosts expire. The ghost tick runs only while it is above 0. */
	private const val GHOSTS = "#mbc.ghosts"
	private const val NEW = "ra.mb_ghost.new"

	/** How long ghosts stay, in ticks. */
	const val GHOST_TICKS = 600

	private val BEST = MultiblockLib.Closest.BEST
	private val CODE = MultiblockLib.Closest.CODE
	private val OK = MultiblockLib.Closest.OK
	private val SHOW = MultiblockLib.Ghost.SHOW
	private val LOOK = MultiblockLib.Ghost.LOOK
	private val GHOST = MultiblockLib.Ghost.TAG

	private val reset = MultiblockLib.Closest.reset
	private val arm = ref(Ns.LIB_MULTIBLOCK, "ghost/arm")

	private fun fn(spec: MultiblockSpec, path: String) = ref(Ns.LIB_MULTIBLOCK, "spec/${spec.id}/$path")
	fun countOf(spec: MultiblockSpec, facing: String) = fn(spec, "count/$facing")
	private fun ghostOf(spec: MultiblockSpec, facing: String) = fn(spec, "ghost/$facing")
	private fun showOf(spec: MultiblockSpec, facing: String) = fn(spec, "show/$facing")
	private fun showAutoOf(spec: MultiblockSpec) = fn(spec, "show_auto")

	/** The blocks around the base: every block of [spec] turned to [facing], the base's own excepted. */
	fun around(spec: MultiblockSpec, facing: String) =
		spec.blocksFacing(facing).filter { it.pos != MultiblockSpec.Pos(0, 0, 0) }

	private fun facingIndex(facing: String) = MultiblockSpec.FACINGS.indexOf(facing).coerceAtLeast(0)

	/** The show code of [spec] (the [index]th registered) in [facing]. */
	fun code(index: Int, facing: String) = index * 5 + facingIndex(facing) + 1

	/** The show code of [spec] in its best facing, or the player's when nothing is built. */
	fun autoCode(index: Int) = index * 5 + 5

	/** `, facing north`, or nothing for a structure that does not turn. */
	fun where(spec: MultiblockSpec, facing: String) = if (spec.rotates) ", facing $facing" else ""

	fun Ra.registerClosest(specs: List<MultiblockSpec>) {
		require(specs.size <= 199) { "more than 199 compiled multiblocks: the wrench's show codes have room for 199" }
		for (spec in specs) require(around(spec, spec.facings.first()).isNotEmpty()) { "multiblock '${spec.id}' has no block but its base" }

		// Every distinct match, for the ghost tick's "the right block is here now" test.
		val matches = specs.flatMap { s -> s.blocks.map { it.match } }.distinct()

		// The farthest a ghost can sit from its base's centre, so a base can clear its own.
		val radius = specs.flatMap { s -> s.facings.flatMap { around(s, it) } }
			.maxOfOrNull { b -> sqrt((b.pos.x - 0.25).sq() + (b.pos.y + 0.25).sq() + (b.pos.z - 0.25).sq()) }
			?.let { ceil((it + 0.1) * 10) / 10 } ?: 1.0

		pack.define(reset) {
			raw("scoreboard players set $BEST $T 0")
			raw("scoreboard players set $CODE $T -1")
			raw("scoreboard players set $OK $T 0")
			raw("scoreboard players set $K1000 $T 1000")
		}

		specs.forEachIndexed { i, spec ->
			for (facing in spec.facings) {
				pack.define(countOf(spec, facing)) { count(spec, facing) }
				pack.define(ghostOf(spec, facing)) { ghost(spec, facing, matches) }
				pack.define(showOf(spec, facing)) {
					raw("scoreboard players set $CODE $T ${code(i, facing)}")
					raw("function ${MultiblockLib.Closest.info.asId()}")
					raw("execute align xyz store result score $GHOSTED $T run function ${ghostOf(spec, facing).asId()}")
					raw("function ${arm.asId()}")
					raw("return run scoreboard players get $GHOSTED $T")
				}
			}

			// At a base: keeps the best of this structure's facings over what the scores hold.
			// Compared as a share of the blocks, in thousandths, so a 3-block drill and a 26-block
			// forge are measured alike.
			pack.define(MultiblockLib.Closest.spec(spec.id)) {
				for (facing in spec.facings) {
					val total = around(spec, facing).size
					raw("execute store result score $R $T run function ${countOf(spec, facing).asId()}")
					raw("scoreboard players operation #mbc.n $T = $R $T")
					raw("scoreboard players operation $R $T *= $K1000 $T")
					raw("scoreboard players set $TOT $T $total")
					raw("scoreboard players operation $R $T /= $TOT $T")
					raw("execute if score $R $T > $BEST $T run scoreboard players set $CODE $T ${code(i, facing)}")
					raw("execute if score $R $T > $BEST $T run scoreboard players operation $OK $T = #mbc.n $T")
					raw("execute if score $R $T > $BEST $T run scoreboard players operation $BEST $T = $R $T")
				}
			}

			// Its best facing, or the way the player looks (#mbc.look, a facing index) on a bare base.
			pack.define(showAutoOf(spec)) {
				raw("function ${reset.asId()}")
				raw("function ${MultiblockLib.Closest.spec(spec.id).asId()}")
				if (!spec.rotates) {
					raw("return run function ${showOf(spec, spec.symmetricFacing).asId()}")
					return@define
				}
				for (facing in spec.facings) {
					raw("execute if score $CODE $T matches ${code(i, facing)} run return run function ${showOf(spec, facing).asId()}")
					raw("execute if score $CODE $T matches -1 if score $LOOK $T matches ${facingIndex(facing)} run return run function ${showOf(spec, facing).asId()}")
				}
				raw("return run function ${showOf(spec, spec.facings.first()).asId()}")
			}
		}

		// At a base: every structure of a tier.
		for ((tier, members) in specs.groupBy { it.tier }) pack.define(MultiblockLib.Closest.tier(tier)) {
			raw("function ${reset.asId()}")
			for (spec in members) raw("function ${MultiblockLib.Closest.spec(spec.id).asId()}")
		}

		// storage ra:multiblock closest, for the structure and facing #mbc.code names.
		pack.define(MultiblockLib.Closest.info) {
			raw("data remove storage ra:multiblock closest")
			specs.forEachIndexed { i, spec ->
				for (facing in spec.facings) {
					val snbt = "{id:${StorageView.str(spec.id)},name:${StorageView.str(spec.name)},hint:${StorageView.str(spec.hint)}," +
						"facing:${StorageView.str(facing)},where:${StorageView.str(where(spec, facing))},total:${around(spec, facing).size}}"
					raw("execute if score $CODE $T matches ${code(i, facing)} run return run data modify storage ra:multiblock closest set value $snbt")
				}
			}
			raw("return 0")
		}

		// At a base, #mbc.show a show code: clears the base's ghosts, then draws the asked
		// structure's. Returns how many it drew, or -1 for a code no structure has.
		pack.define(MultiblockLib.Ghost.show) {
			raw("function ${MultiblockLib.Ghost.clearHere.asId()}")
			specs.forEachIndexed { i, spec ->
				for (facing in spec.facings)
					raw("execute if score $SHOW $T matches ${code(i, facing)} run return run function ${showOf(spec, facing).asId()}")
				raw("execute if score $SHOW $T matches ${autoCode(i)} run return run function ${showAutoOf(spec).asId()}")
			}
			raw("data remove storage ra:multiblock closest")
			raw("return -1")
		}

		pack.define(MultiblockLib.Ghost.clearHere) {
			raw("execute align xyz positioned ~0.5 ~ ~0.5 run kill @e[type=minecraft:block_display,tag=$GHOST,distance=..$radius]")
		}

		// The ghosts just drawn expire GHOST_TICKS from now, by game time: a ghost whose chunk
		// unloads keeps its deadline and goes at the next tick or the next show, whichever runs.
		pack.define(arm) {
			raw("execute store result score $NOW $T run time query gametime")
			// Ghosts past their deadline anywhere loaded: ones whose chunk was unloaded while the
			// tick ran come back expired, and the tick has stopped by then.
			raw("execute as @e[type=minecraft:block_display,tag=$GHOST,tag=!$NEW] if score @s ${Obj.MB_TIMER} <= $NOW $T run kill @s")
			raw("scoreboard players operation @e[type=minecraft:block_display,tag=$NEW] ${Obj.MB_TIMER} = $NOW $T")
			raw("scoreboard players add @e[type=minecraft:block_display,tag=$NEW] ${Obj.MB_TIMER} $GHOST_TICKS")
			raw("tag @e[type=minecraft:block_display,tag=$NEW] remove $NEW")
			raw("execute if score $GHOSTED $T matches 1.. run scoreboard players set $GHOSTS ${Obj.MB_TIMER} $GHOST_TICKS")
		}

		// Every tick while ghosts are out: expired ones go, and so does each ghost whose block has
		// been put in place. When the last deadline passes, any left over go too.
		pack.define(MultiblockLib.Ghost.tick) {
			raw("execute unless score $GHOSTS ${Obj.MB_TIMER} matches 1.. run return 0")
			raw("scoreboard players remove $GHOSTS ${Obj.MB_TIMER} 1")
			raw("execute store result score $NOW $T run time query gametime")
			raw("execute as @e[type=minecraft:block_display,tag=$GHOST] if score @s ${Obj.MB_TIMER} <= $NOW $T run kill @s")
			matches.forEachIndexed { j, match ->
				raw("execute as @e[type=minecraft:block_display,tag=$GHOST.m$j] at @s if block ~ ~ ~ $match run kill @s")
			}
			raw("execute if score $GHOSTS ${Obj.MB_TIMER} matches 0 run kill @e[type=minecraft:block_display,tag=$GHOST]")
		}
		pack.hook(Ns.LIB_MULTIBLOCK, MultiblockLib.Hooks.TICK, MultiblockLib.Ghost.tick)
	}

	private fun Double.sq() = this * this

	/** At a base: how many of the blocks around it stand, for [spec] turned to [facing]. */
	private fun Function.count(spec: MultiblockSpec, facing: String) {
		raw("scoreboard players set $N $T 0")
		for (b in around(spec, facing))
			raw("execute if block ~${b.pos.x} ~${b.pos.y} ~${b.pos.z} ${b.match} run scoreboard players add $N $T 1")
		raw("return run scoreboard players get $N $T")
	}

	/**
	 * At a base, block-aligned: a ghost at every block of [spec] turned to [facing] that is wrong
	 * or missing. Half a block, centred, glowing so it shows through a wrong block. Returns how
	 * many it drew.
	 */
	private fun Function.ghost(spec: MultiblockSpec, facing: String, matches: List<String>) {
		raw("scoreboard players set $GHOSTED $T 0")
		for (b in around(spec, facing)) {
			val at = "~${b.pos.x} ~${b.pos.y} ~${b.pos.z}"
			val to = "~${b.pos.x + 0.25} ~${b.pos.y + 0.25} ~${b.pos.z + 0.25}"
			val tags = listOf("ra", GHOST, NEW, "$GHOST.m${matches.indexOf(b.match)}").joinToString(",") { "\"$it\"" }
			val nbt = "{block_state:${blockState(spec, b.match)},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[0.5f,0.5f,0.5f]}," +
				"Glowing:1b,glow_color_override:5636095,brightness:{sky:15,block:15},Tags:[$tags]}"
			raw("execute unless block $at ${b.match} run summon minecraft:block_display $to $nbt")
			raw("execute unless block $at ${b.match} run scoreboard players add $GHOSTED $T 1")
		}
		raw("return run scoreboard players get $GHOSTED $T")
	}

	/** `{id:"minecraft:furnace",properties:{lit:"true"}}`: what a ghost shows for [match]. */
	private fun blockState(spec: MultiblockSpec, match: String): String {
		val shown = if (match.startsWith("#")) spec.previews.getValue(match) else match
		val id = shown.substringBefore('[').let { if (':' in it) it else "minecraft:$it" }
		val states = if ('[' in shown) shown.substringAfter('[').removeSuffix("]").split(',').filter { it.isNotBlank() }
			.joinToString(",", ",properties:{", "}") { kv -> kv.split('=').let { "${it[0].trim()}:${StorageView.str(it[1].trim())}" } }
		else ""
		return "{id:${StorageView.str(id)}$states}"
	}
}
