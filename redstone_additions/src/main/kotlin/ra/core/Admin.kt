package ra.core

import io.github.ayfri.kore.functions.Function
import ra.core.block.readProperty

/**
 * ADMINS: who they are, and why the Data Handler sets them no limits.
 *
 * WHO. A player holding the tag [TAG], `ra.admin`. Opening the server settings
 * (`/function ra_settings:admin`, permission level 2) is what grants it, and it persists until
 * revoked (see ra.settings.Admin). Every "is this player an admin?" in the pack is a test of this
 * one tag; nothing else (operator level, game mode) counts.
 *
 * NO LIMITS. In the Data Handler and the Clipboard an admin meets none of the players' limits:
 *   - a number's `min` and `max` (a radius, a range, a rate, a cooldown) do not apply;
 *   - a list's longest length does not apply (only [LIST_CAP], a technical one);
 *   - a vec3's range does not apply;
 *   - `adminOnly` properties are theirs to change, hidden ones too.
 *
 * What stays is what keeps the game and the pack working, never a balance choice:
 *   - the input sanitising: a text is checked against its [TextFormat], a number is parsed as a
 *     number, a vec3 is three integers. Player text never becomes a command, admin or not;
 *   - TECHNICAL BOUNDS, the [adminMin] / [adminMax] of a declaration: the values past which the
 *     block would break, each as wide as the game allows. By default a number's admin range is
 *     its `min` (the smallest value the block can work with: a cooldown of 1 tick, a radius of 1)
 *     up to [NUMBER_CAP]; a declaration widens or narrows it where the block's commands need it,
 *     with the reason next to it. See the Data Handler docs, "Admins", for the list.
 *
 *     number("radius", min = 1, max = 32, adminMax = Admin.WORLD)
 *
 * WHERE THE LIMITS ARE CHECKED. At EDIT time: the players' range for a player, the admin range
 * for an admin (the Data Handler's number form and typed number, the vec3 editor, the list
 * editor, the Clipboard's paste). At USE time only against the technical bounds
 * ([readCappedProperty], `readVec3`). A block therefore keeps a value an admin gave it, whoever
 * triggers it later, with no "who set this" state on the block: a value outside the players'
 * range can only have been written by an admin (or the Creative Data Handler, or a command), and
 * the menus show it marked " (admin)" in gold ([outsidePlayerRange]).
 *
 * ADMIN VALUES SURVIVE. Because nothing records who set a value, the players' range is the mark:
 *   - a player cannot change a number or a vec3 outside their range, or a list longer than they
 *     may make it (the Data Handler refuses with the reason; only an admin can);
 *   - a player's Clipboard paste leaves such a value on the target as it is;
 *   - a wrench cycle leaves it as it is;
 *   - block code clamps only to the technical bounds.
 */
object Admin {
	/** On a player: server-settings access. The one source of truth for "is an admin". */
	const val TAG = "ra.admin"

	/** The schema keys of a number's admin range (its technical bounds), and a list's longest length for an admin. */
	const val MIN_KEY = "admin_min"
	const val MAX_KEY = "admin_max"
	const val LEN_KEY = "admin_max_length"

	/**
	 * A number's admin ceiling when its declaration names none: far past any balance value, and
	 * low enough that a time added to the game time, or a value added to another of its size,
	 * stays inside a 32-bit score (2,147,483,647).
	 */
	const val NUMBER_CAP = 1_000_000_000

	/**
	 * A distance's admin ceiling (a radius or a range in a selector's `distance=..`, a box's
	 * `dx`/`dy`/`dz`): the world is 60 million blocks across, so nothing is farther than this.
	 */
	const val WORLD = 30_000_000

	/**
	 * A list's longest length for an admin when its declaration names none: each entry is walked
	 * by a recursive function, and the game stops a function chain at 65,536 commands
	 * (`maxCommandChainLength`), which would cut the rest of the tick short.
	 */
	const val LIST_CAP = 256

	/** What a row says next to an admin-only property or an admin-range value. */
	const val MARK = " (admin)"

	/** Why an admin-only property is locked, and what its mark says on hover. */
	const val ONLY_REASON = "Only server admins (server-settings access) can change this."

	/** Over-range mark's hover: a value outside the players' range. */
	const val OVER_REASON = "Outside the players' range: set by a server admin, and only an admin can change it. The block keeps it."

	/** Its colour: the gold of the menus' own headings, so it reads as a label, not an error. */
	const val MARK_COLOR = "gold"

	/**
	 * Edit time: the bounds in scores [min] / [max] (objective [obj]) become the declaration's
	 * `admin_min` / `admin_max` when [adminCond] (an execute condition,
	 * `if score #dh.adm ra.temp matches 1`) holds. [spec] is where the declaration is,
	 * `storage ra:dh spec`. A declared number always has both (PropSpec.snbt).
	 */
	fun Function.adminBounds(spec: String, min: String, max: String, obj: String, adminCond: String) {
		raw("execute $adminCond if data $spec.$MIN_KEY store result score $min $obj run data get $spec.$MIN_KEY")
		raw("execute $adminCond if data $spec.$MAX_KEY store result score $max $obj run data get $spec.$MAX_KEY")
	}

	/**
	 * Score [into] = 1 when the number at [value] is outside the players' range (`min`..`max`) of
	 * the declaration at [spec], so only an admin could have set it; else 0. Scratch scores
	 * `#adm.v` / `#adm.lo` / `#adm.hi`. No early return: this is spliced into longer functions.
	 */
	fun Function.outsidePlayerRange(spec: String, value: String, into: String, obj: String) {
		val has = "if data $spec.$MAX_KEY if data $value"
		raw("scoreboard players set $into $obj 0")
		raw("execute $has store result score #adm.v $obj run data get $value")
		raw("execute $has store result score #adm.lo $obj run data get $spec.min")
		raw("execute $has store result score #adm.hi $obj run data get $spec.max")
		raw("execute $has unless score #adm.v $obj >= #adm.lo $obj run scoreboard players set $into $obj 1")
		raw("execute $has unless score #adm.v $obj <= #adm.hi $obj run scoreboard players set $into $obj 1")
	}

	/**
	 * Use time: `data.properties.<name>` of `@s` into `#prop ra.temp`, [default] when missing,
	 * never below [min] and never above [adminMax]: the property's technical bounds, so pass its
	 * declaration's admin range. NOT clamped to the players' range: that was checked when the
	 * value was written, and clamping here would undo a value an admin set. As the block's marker.
	 *
	 * [writeBack]: a value above the cap is also corrected on the block, so the Goggles and the
	 * Data Handler (which read the stored value) agree with what the block does.
	 */
	fun Function.readCappedProperty(name: String, default: Int, min: Int, adminMax: Int, writeBack: Boolean = false) {
		readProperty(name, default, min)
		val over = "execute if score #prop ${Obj.TEMP} matches ${adminMax + 1}.. run"
		if (writeBack) raw("$over data modify entity @s data.properties.$name set value $adminMax")
		raw("$over scoreboard players set #prop ${Obj.TEMP} $adminMax")
	}
}
