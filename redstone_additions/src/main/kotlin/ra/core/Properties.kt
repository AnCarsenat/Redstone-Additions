package ra.core

/**
 * BLOCK PROPERTY SCHEMAS: what a block type's `data.properties` hold, declared next to the block.
 *
 * ```kotlin
 * properties(block) {
 *     number("delay", min = 1, max = 9999)
 *     bool("inverted")
 *     text("channel")
 *     list("targets", max = 15, pad = true)
 *     item("filter_item")
 *     number("generation_rate", min = 1, readonly = true)
 *     vec3("target", Vec3Spec(min = Vec3i(-16), max = Vec3i(16)))   // see Vec3Props.kt
 *     direction("facing", default = "south")                       // see DirectionProps.kt
 *     facing("rotation", FacingSpec())                             // yaw / pitch, DirectionProps.kt
 *     color("background", ColorSpec(alpha = true))                // see ColorProps.kt
 * }
 * ```
 *
 * Declaration order is menu order. The schema is generated into `storage ra:dh types` at load
 * (`ra:tools/data_handler/init_registry`), one compound per block type, rewritten every load:
 *
 *   types."<type>".<name> = {type:"number",code:1,min:1,max:9999,i:0,readonly:0b,admin_only:0b,visible:1b,goggles:1b}
 *
 * `code` is [PropType.code], so a reader takes the type with one `data get` into a score rather than
 * a compound match per type; the flags are bytes for the same reason.
 *   order."<type>"        = ["delay", ...]
 *
 * so the Data Handler and the wrench answer "what is <name> on this block?" with one compound
 * lookup, and nothing walks a list per tick.
 *
 * Flags:
 *   readonly    the block's own working value. Shown, never editable by the Data Handler, never
 *               cycled by the wrench. The Creative Data Handler still edits it.
 *   adminOnly   only players holding `ra.admin` (server-settings access, [Admin.TAG]) may change
 *               it. Others see it locked, with the reason on hover; the write re-checks. Every
 *               player sees the row marked "(admin)".
 *   adminMin / adminMax  a number's technical bounds, the only ones an admin meets (admins have
 *               no players' limits, see [Admin]). Default: `min` up to [Admin.NUMBER_CAP]. For a
 *               list, adminMax is its longest length for an admin (default [Admin.LIST_CAP], or
 *               `max` for a padded list, whose length is its shape).
 *   visible     false: not shown to players without `ra.admin`, and not editable by them. Admins
 *               see it greyed "hidden from players" and can edit it.
 *   goggles     whether a `prop_line` of it is drawn on the Goggles billboard. Unset (null) follows
 *               `visible`; true shows it even when hidden from the Data Handler; false keeps a
 *               visible but uninteresting value (a fixed cooldown) off the billboard. Generated as
 *               the resolved byte `goggles:1b|0b`, so the Goggles decide with one compound match.
 *               Not written for a dynamic property: the instance's `property_types` decides.
 *
 * DYNAMIC (allowed, discouraged): a property declared `dynamic(name)` takes its type and flags
 * from the block instance, `data.property_types.<name>` on the marker (same shape as above),
 * instead of from this schema. Every dynamic declaration is a build warning: the type then lives
 * in world data, where nothing checks it.
 */
enum class PropType(val id: String, val code: Int) {
	TEXT("text", 0),
	NUMBER("number", 1),
	BOOL("bool", 2),
	LIST("list", 3),

	/** Text that is an item id; the Data Handler offers [Set from hand]. */
	ITEM("item", 4),

	/** Three integers `{x,y,z}`, a position or an offset; see [Vec3Spec] (Vec3Props.kt). */
	VEC3("vec3", 6),

	/** One of the six faces, a string: `"down"`, `"up"`, `"north"`, ...; see [direction] (DirectionProps.kt). */
	DIRECTION("direction", 7),

	/** A yaw and a pitch in whole degrees, `{yaw, pitch}`; see [FacingSpec] (DirectionProps.kt). */
	FACING("facing", 8),

	/** A colour as one int, RGB or ARGB; see [ColorSpec] (ColorProps.kt). */
	COLOR("color", 9),

	/**
	 * One of a fixed list of strings, picked with a button each (a Liquid Filter's medium); see
	 * [choice]. Stored as the string, so a block reads it as it reads text.
	 */
	CHOICE("choice", 10),
}

/** The most options a [PropType.CHOICE] may have: one button each on the Data Handler's line. */
const val MAX_CHOICES = 12

data class PropSpec(
	val name: String,
	val type: PropType,
	val min: Int? = null,
	val max: Int? = null,
	/** A number's technical ceiling, an admin's only one (players stop at [max]); a list's longest length for an admin. See [Admin]. */
	val adminMax: Int? = null,
	/** A list's entry type; only [PropType.TEXT] is checked. */
	val of: PropType? = null,
	/** A list's longest length. */
	val maxLength: Int? = null,
	/** A list padded with "" up to [maxLength] when written. */
	val pad: Boolean = false,
	val readonly: Boolean = false,
	val adminOnly: Boolean = false,
	val visible: Boolean = true,
	val dynamic: Boolean = false,
	/** What a text value may contain; see [TextFormat]. Null: [TextFormat.ID] for text, items and list entries. */
	val format: TextFormat? = null,
	/** With [adminOnly]: the GLOBAL bool setting that, when on, lets every player edit it. */
	val adminSetting: String? = null,
	/**
	 * A text that must be the only one of its kind in the world: the Data Handler refuses a value
	 * that is already a key of the compound `storage <first> <second>`, unless it is the block's
	 * own current value (a Teleport Anchor's id, keyed in `storage ra:ender anchors`). The value
	 * is pasted as a path key, so the format must be [TextFormat.ID] or [TextFormat.TAG].
	 */
	val unique: Pair<String, String>? = null,
	/** The Data Handler's label before a list entry's number ("Strength " -> "Strength 3"). */
	val entryLabel: String? = null,
	/** Goggles billboard: null follows [visible]. See the class comment. */
	val goggles: Boolean? = null,
	/**
	 * What the Data Handler shows, marked "(default)", for a block that does not carry this
	 * property yet (one placed before it existed), as SNBT: `5`, `1b`, `"@e"`, `["custom_tag"]`.
	 * Written to the block on the first edit. Null: no default is made up (a block's code may read
	 * a missing value as anything; a cooldown read with a fallback of 20 is not 0): such a row
	 * shows "(not set)" with an empty value instead. Give one wherever the block has a known
	 * starting value, the one its placement writes.
	 */
	val default: String? = null,
	/** A number's technical floor, an admin's only one (players stop at [min]). Null: [min]. See [Admin]. */
	val adminMin: Int? = null,
	/** A vec3's range, unit, grid, frame and nudge steps. */
	val vec3: Vec3Spec? = null,
	/** A facing's ranges, grid, nudge steps and frame. */
	val facing: FacingSpec? = null,
	/** A colour's alpha, "none" and default. */
	val color: ColorSpec? = null,
	/** A choice's options: the value stored, and the name shown on its button. */
	val choices: List<Pair<String, String>>? = null,
	/** An item property whose block also takes an item or block tag (`#minecraft:logs`). */
	val tags: Boolean = false,
) {
	init {
		require(name.matches(Regex("[a-z_][a-z0-9_]*"))) { "property name '$name' must be [a-z_][a-z0-9_]*" }
		require(type == PropType.NUMBER || (min == null && max == null)) { "$name: only a number has bounds" }
		require(type == PropType.LIST || (of == null && maxLength == null && !pad)) { "$name: only a list has of / max / pad" }
		require(adminSetting == null || adminOnly) { "$name: adminSetting needs adminOnly" }
		require(adminMax == null || type == PropType.LIST || (max != null && adminMax >= max)) { "$name: adminMax must not be below max" }
		require(adminMax == null || type != PropType.LIST || (maxLength != null && adminMax >= maxLength)) { "$name: a list's adminMax must not be below max" }
		require(adminMin == null || (type == PropType.NUMBER && min != null && adminMin <= min)) { "$name: adminMin is a number's, not above min" }
		require((type == PropType.VEC3) == (vec3 != null)) { "$name: a vec3 needs its Vec3Spec, and only a vec3 has one" }
		require((type == PropType.FACING) == (facing != null)) { "$name: a facing needs its FacingSpec, and only a facing has one" }
		require((type == PropType.COLOR) == (color != null)) { "$name: a color needs its ColorSpec, and only a color has one" }
		require((type == PropType.CHOICE) == (choices != null)) { "$name: a choice needs its options, and only a choice has them" }
		require(choices == null || (choices.size in 1..MAX_CHOICES && choices.all { it.first.matches(Regex("[a-z0-9_.:/-]*")) && '"' !in it.second && '\\' !in it.second } && choices.map { it.first }.distinct().size == choices.size)) { "$name: 1 to $MAX_CHOICES distinct options, values in [a-z0-9_.:/-]" }
		require(!tags || type == PropType.ITEM) { "$name: only an item takes tags" }
		require(unique == null || (type == PropType.TEXT && format in listOf(TextFormat.ID, TextFormat.TAG))) { "$name: unique needs a text in format ID or TAG" }
	}

	/** The registry entry, `{type:"number",min:1,...}`, at menu position [index]. */
	fun snbt(index: Int): String = buildList {
		if (dynamic) add("dynamic:1b") else {
			add("type:\"${type.id}\"")
			add("code:${type.code}")
		}
		min?.let { add("min:$it") }
		max?.let { add("max:$it") }
		if (type == PropType.NUMBER && !dynamic) {
			add("${Admin.MIN_KEY}:${adminMin ?: min ?: 0}")
			add("${Admin.MAX_KEY}:${adminMax ?: Admin.NUMBER_CAP}")
		}
		of?.let { add("of:\"${it.id}\""); add("of_code:${it.code}") }
		maxLength?.let { add("max_length:$it") }
		if (type == PropType.LIST && !dynamic) add("${Admin.LEN_KEY}:${adminMax ?: if (pad) maxLength ?: Admin.LIST_CAP else Admin.LIST_CAP}")
		if (pad) add("pad:1b")
		add("readonly:${if (readonly) 1 else 0}b")
		add("admin_only:${if (adminOnly) 1 else 0}b")
		add("visible:${if (visible) 1 else 0}b")
		if (type == PropType.TEXT || type == PropType.ITEM || type == PropType.LIST) add("fmt:${(format ?: TextFormat.ID).code}")
		adminSetting?.let { add("admin_setting:\"$it\"") }
		unique?.let { (st, path) -> add("unique:{storage:\"$st\",path:\"$path\"}") }
		entryLabel?.let { add("entry_label:\"$it\"") }
		vec3?.let { add(it.snbtFields()) }
		facing?.let { add(it.snbtFields()) }
		color?.let { add(it.snbtFields()) }
		choices?.let { c ->
			add(c.joinToString(",", "ch:[", "]") { "\"${it.first}\"" })
			add(c.joinToString(",", "chn:[", "]") { "\"${it.second}\"" })
			add(c.joinToString(",", "chb:[", "]") { "\"[${it.second}]\"" })
		}
		if (tags) add("tags:1b")
		if (!dynamic) add("goggles:${if (goggles ?: visible) 1 else 0}b")
		add("i:$index")
	}.joinToString(",", "{", "}")
}

/** The `properties { }` builder. */
class PropertiesBuilder {
	/** Text formats, admin settings and pickers have their own builders: see PropFormats.kt. */
	internal val specs = mutableListOf<PropSpec>()

	private fun add(spec: PropSpec) {
		require(specs.none { it.name == spec.name }) { "property ${spec.name} declared twice" }
		specs += spec
	}

	/**
	 * [adminMin] / [adminMax]: the technical bounds, the only ones an admin meets; default [min]
	 * up to [Admin.NUMBER_CAP]. Name them where the block's commands need it, with the reason.
	 */
	fun number(name: String, min: Int = 0, max: Int = 9999, readonly: Boolean = false, adminOnly: Boolean = false, visible: Boolean = true, goggles: Boolean? = null, default: Int? = null, adminMax: Int? = null, adminMin: Int? = null) =
		add(PropSpec(name, PropType.NUMBER, min, max, adminMax, readonly = readonly, adminOnly = adminOnly, visible = visible, goggles = goggles, default = default?.toString(), adminMin = adminMin))

	fun bool(name: String, readonly: Boolean = false, adminOnly: Boolean = false, visible: Boolean = true, goggles: Boolean? = null, default: Boolean? = null) =
		add(PropSpec(name, PropType.BOOL, readonly = readonly, adminOnly = adminOnly, visible = visible, goggles = goggles, default = default?.let { if (it) "1b" else "0b" }))

	fun text(name: String, readonly: Boolean = false, adminOnly: Boolean = false, visible: Boolean = true, goggles: Boolean? = null, default: String? = null) =
		add(PropSpec(name, PropType.TEXT, readonly = readonly, adminOnly = adminOnly, visible = visible, goggles = goggles, default = default?.let(::snbtString)))

	/** [tags]: the block also takes an item or block tag, `#minecraft:logs` (its command is `if items` or `if block`). */
	fun item(name: String, readonly: Boolean = false, adminOnly: Boolean = false, visible: Boolean = true, goggles: Boolean? = null, default: String? = null, tags: Boolean = false) =
		add(PropSpec(name, PropType.ITEM, readonly = readonly, adminOnly = adminOnly, visible = visible, goggles = goggles, default = default?.let(::snbtString), tags = tags))

	/**
	 * One of [options] (value to the name on its button), picked with a button each in the Data
	 * Handler: nothing typed. A value of "" is allowed (a Liquid Filter's "Any").
	 */
	fun choice(name: String, options: List<Pair<String, String>>, default: String? = null, readonly: Boolean = false, adminOnly: Boolean = false, visible: Boolean = true, goggles: Boolean? = null) =
		add(PropSpec(name, PropType.CHOICE, readonly = readonly, adminOnly = adminOnly, visible = visible, goggles = goggles, default = default?.let(::snbtString), choices = options))

	/** [default]: the list's value as SNBT, `["a","b"]`. [adminMax]: its longest length for an admin. */
	fun list(
		name: String, of: PropType? = null, max: Int? = null, pad: Boolean = false,
		readonly: Boolean = false, adminOnly: Boolean = false, visible: Boolean = true, goggles: Boolean? = null, default: String? = null,
		adminMax: Int? = null,
	) = add(PropSpec(name, PropType.LIST, of = of, maxLength = max, pad = pad, readonly = readonly, adminOnly = adminOnly, visible = visible, goggles = goggles, default = default, adminMax = adminMax))

	/** Type and flags come from each block instance (`data.property_types.<name>`). Discouraged. */
	fun dynamic(name: String) = add(PropSpec(name, PropType.TEXT, dynamic = true))
}

/** [value] as a quoted SNBT string. */
internal fun snbtString(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
