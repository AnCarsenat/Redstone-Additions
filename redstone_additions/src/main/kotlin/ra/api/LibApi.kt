package ra.api

import ra.core.Ns
import ra.core.namedProvider
import ra.core.ref

/**
 * Public entry points of the shared libraries, as typed references.
 *
 * These objects are the contract between a library and its callers. The library defines each
 * function with `define(RaLib.Redstone.detect) { ... }`; callers write
 * `function(RaLib.Redstone.detect)`. Moving or renaming a function is one edit here, and
 * Kore's validation fails the build if a reference has no definition.
 *
 * Only cross-namespace entry points belong here. A library's private helpers stay private to its
 * package.
 */
object RaLib {
	val init = ref(Ns.LIB, "init")

	/** Custom-block placement. See ra.lib.placement. */
	object Placement {
		/** Macro `{block_id, block_tag, dir_type}`. Places the block and summons its marker tagged `ra.new`. */
		val place = ref(Ns.LIB, "placement/place")
	}

	/** Redstone power readers. Cheapest first: [any] < [detectSwitch] < [Local] < [side] < [detect] < [detectLocal]. */
	object Redstone {
		val any = ref(Ns.LIB, "redstone/any")
		val detectSwitch = ref(Ns.LIB, "redstone/detect_switch")
		val detect = ref(Ns.LIB, "redstone/detect")
		val detectLocal = ref(Ns.LIB, "redstone/detect_local")
		val side = ref(Ns.LIB, "redstone/side")
		val countInputs = ref(Ns.LIB, "redstone/count_inputs")
		val clear = ref(Ns.LIB, "redstone/clear")

		object Local {
			val front = ref(Ns.LIB, "redstone/local/front")
			val back = ref(Ns.LIB, "redstone/local/back")
			val left = ref(Ns.LIB, "redstone/local/left")
			val right = ref(Ns.LIB, "redstone/local/right")
			val up = ref(Ns.LIB, "redstone/local/up")
			val down = ref(Ns.LIB, "redstone/local/down")
		}
	}

	/** Container helpers. `insert` destroys overflow: prefer [insertOrDrop] or [moveSlot]. */
	object Inventory {
		val moveSlot = ref(Ns.LIB, "inventory/move_slot")
		val insertOrDrop = ref(Ns.LIB, "inventory/insert_or_drop")
		val insert = ref(Ns.LIB, "inventory/insert")
		val remove = ref(Ns.LIB, "inventory/remove")
		val findFreeSlot = ref(Ns.LIB, "inventory/find_free_slot")
		val hasFreeSlot = ref(Ns.LIB, "inventory/has_free_slot")
		val canAcceptOne = ref(Ns.LIB, "inventory/can_accept_one")
		val consumeEntry0 = ref(Ns.LIB, "inventory/consume_entry0")
		val consumeEntry0Count = ref(Ns.LIB, "inventory/consume_entry0_count")
		val containerSize = ref(Ns.LIB, "inventory/container_size")
		val clear = ref(Ns.LIB, "inventory/clear")
	}

	/** Shared network engine for fluids, gases, items and electricity. */
	object Transport {
		val tick = ref(Ns.LIB, "transport/tick")
		val markDirty = ref(Ns.LIB, "transport/mark_dirty")
		val updateConnectionStatus = ref(Ns.LIB, "transport/update_connection_status")

		object Net {
			val join = ref(Ns.LIB, "transport/net/join")
			val rejoin = ref(Ns.LIB, "transport/net/rejoin")
			val leave = ref(Ns.LIB, "transport/net/leave")
			val offer = ref(Ns.LIB, "transport/net/offer")
			val take = ref(Ns.LIB, "transport/net/take")
			val takeAny = ref(Ns.LIB, "transport/net/take_any")
			val read = ref(Ns.LIB, "transport/net/read")

			/**
			 * Named provider `ra_lib:transport/net/free`: `#net_capacity - #net_amount` (ra.tr.tmp),
			 * the room left on the network [read] just loaded. Negative while an overfull network
			 * waits for its clamp, exactly as the subtraction it replaces.
			 */
			val free = namedProvider(Ns.LIB, "transport/net/free")
		}
	}

	/** Draw one block's look over another block's mechanics (see "Block Skins"). */
	object Skin {
		val apply = ref(Ns.LIB, "skin/apply")
		val applyStatic = ref(Ns.LIB, "skin/apply_static")
		/** `{real, skin, id, facing}`: a skin with a fixed facing, over a real block that has none. */
		val applyFacing = ref(Ns.LIB, "skin/apply_facing")
		val applyLit = ref(Ns.LIB, "skin/apply_lit")
		val setLit = ref(Ns.LIB, "skin/set_lit")
		val clear = ref(Ns.LIB, "skin/clear")
	}

	/** Typed player input sessions (trigger + writable book backends). */
	object Input {
		val tick = ref(Ns.LIB, "input/tick")
		val openNumber = ref(Ns.LIB, "input/open_number")
		val openText = ref(Ns.LIB, "input/open_text")
		val openChoice = ref(Ns.LIB, "input/open_choice")
		val poll = ref(Ns.LIB, "input/poll")
		val consume = ref(Ns.LIB, "input/consume")
		val cancel = ref(Ns.LIB, "input/cancel")
		val sessionCreate = ref(Ns.LIB, "input/session/create")
		val routerOpen = ref(Ns.LIB, "input/router/open")
		val routerSelectBackend = ref(Ns.LIB, "input/router/select_backend")
	}

	/** Is a text value safe to paste into a command? See ra/core/PropFormats.kt. */
	object Safe {
		/** storage ra:safe {s, f} -> 1 when s is a string in TextFormat f. */
		val check = ref(Ns.LIB, "safe/check")
		/** Macro `{p, f}`, as a marker: 1 when data.properties.<p> is safe; cached by value. */
		val guard = ref(Ns.LIB, "safe/guard")
		/** storage ra:safe {s, f} -> storage ra:safe out, s made safe in TextFormat f; 1 when usable. The core sanitiser. */
		val clean = ref(Ns.LIB, "safe/clean")
		/** storage ra:safe {s} -> storage ra:safe n (int) and #sf.n ra.temp; 1 when s is a number. */
		val number = ref(Ns.LIB, "safe/number")
	}

	object Util {
		/** Macro `{name, default, min}`: reads numeric `data.properties.<name>` into `#prop ra.temp`. Hot path, keep it tiny. */
		val property = ref(Ns.LIB, "util/property")
	}
}

/** `ra_lib_multiblock`: assembly, validation and disassembly of multiblock structures. */
object MultiblockLib {
	val init = ref(Ns.LIB_MULTIBLOCK, "init")
	val register = ref(Ns.LIB_MULTIBLOCK, "register")
	val tryAssemble = ref(Ns.LIB_MULTIBLOCK, "try_assemble")
	val tryTier = ref(Ns.LIB_MULTIBLOCK, "try_tier")
	val validateAll = ref(Ns.LIB_MULTIBLOCK, "validate_all")
	val disassemble = ref(Ns.LIB_MULTIBLOCK, "disassemble")

	object Io {
		val at = ref(Ns.LIB_MULTIBLOCK, "io/at")
		val isBlock = ref(Ns.LIB_MULTIBLOCK, "io/is_block")
		/** Inserts `storage ra:multiblock io_item` into the container here (insert_or_drop); passed by id as `io/at`'s `run` argument. */
		val insertHere = ref(Ns.LIB_MULTIBLOCK, "io/insert_here")
	}

	/**
	 * Which compiled structure a base is closest to (ra.multiblocklib.spec.Closest). Scores on
	 * `ra.temp`: [Closest.BEST] the best share of blocks in place, in thousandths; [Closest.CODE]
	 * the winner as a show code (spec index * 5 + facing index + 1), -1 when nothing is built;
	 * [Closest.OK] its blocks in place. [Closest.info] writes `storage ra:multiblock closest`
	 * `{id,name,hint,facing,where,total}` for [Closest.CODE].
	 */
	object Closest {
		const val BEST = "#mbc.best"
		const val CODE = "#mbc.code"
		const val OK = "#mbc.ok"

		/** At a base: every compiled structure of [tier], each facing. */
		fun tier(tier: String) = ref(Ns.LIB_MULTIBLOCK, "spec/closest/$tier")

		/** At a base: one structure's facings, against the scores already there. */
		fun spec(id: String) = ref(Ns.LIB_MULTIBLOCK, "spec/$id/closest")

		val info = ref(Ns.LIB_MULTIBLOCK, "spec/closest_info")

		/** Zeroes the scores, before [spec] calls that should compare only among themselves. */
		val reset = ref(Ns.LIB_MULTIBLOCK, "spec/closest_reset")
	}

	/**
	 * Ghost blocks: small glowing displays of the blocks a structure still needs, for 30 seconds.
	 * [show]: at a base, with `#mbc.show ra.temp` a show code (spec index * 5 + facing index + 1,
	 * or spec index * 5 + 5 for "its best facing, else `#mbc.look`"); returns how many it drew and
	 * leaves [Closest.info]'s storage set. [clearHere]: at a base, removes its ghosts.
	 */
	object Ghost {
		const val TAG = "ra.mb_ghost"
		const val SHOW = "#mbc.show"
		const val LOOK = "#mbc.look"
		val show = ref(Ns.LIB_MULTIBLOCK, "ghost/show")
		val clearHere = ref(Ns.LIB_MULTIBLOCK, "ghost/clear_here")
		val tick = ref(Ns.LIB_MULTIBLOCK, "ghost/tick")
	}

	/** Function tags other modules add hooks to, as `ns:path` of `#ns:path`. */
	object Hooks {
		const val LOAD = "load"
		const val TICK = "tick"
		const val VALIDATE = "validate"
		const val SETUP_TYPE = "setup_type"
		const val CHECK_STRUCTURE = "check_structure"
		const val ON_BREAK = "on_break"
	}
}
