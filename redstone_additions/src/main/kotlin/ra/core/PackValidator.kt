package ra.core

import io.github.ayfri.kore.DataPack

/**
 * Generation-time checks Kore's validation does not make, run just before the pack is written.
 *
 * Kore checks the rest (configured in [ra.RedstoneAdditions.build]): command syntax against the
 * 26.3 command tree (which catches an `if/unless function` ending a command and a `playsound`
 * pitch above 2.0), `$` lines without a `$(variable)`, references to functions and tags the pack
 * never defines (function tag entries and advancement rewards included), and objectives used but
 * never created. What is left here: SNBT inside a command, which Kore does not read (old inline
 * `function:`/`condition:` keys, `block_state:{Name:}`), empty item summons, ungated load
 * messages, and named `/compute` providers without a file. Every one is always fatal.
 */
object PackValidator {
	// `$` and parentheses are captured so a macro inside the path (`give_$(kit)_kit`) is seen
	// whole and skipped, rather than read as a call to `give_`.
	private val call = Regex("""function (#?)([a-z0-9_.-]+):([a-z0-9_./$()-]+)""")

	private val oldDispatchKey = Regex("""\{\s*(function|condition)\s*:\s*\\?"(minecraft:)?[a-z_]+""")
	private val oldBlockState = Regex("""block_state\s*:\s*\{\s*Name\s*:""")

	/**
	 * 26.3 renamed the dispatch key of inline item modifiers (`function`) and predicates
	 * (`condition`) to `type`. A line still using the old key fails to parse and Minecraft drops
	 * the WHOLE function -- and a function tag listing it then fails too: one Keypad placement
	 * handler written `{function:"minecraft:fill_player_head"}` took `#ra:placement_handlers`
	 * down and with it every block's placement. Also catches a display's `block_state:{Name:...}`,
	 * which 26.3 cannot decode (the command succeeds, the display shows air; only the game log
	 * says why). Kore's command-syntax check reads the command, not the SNBT inside it, so it
	 * catches neither.
	 */
	fun preTwentySixThreeSyntax(pack: DataPack): List<String> =
		(pack.functions + pack.generatedFunctions).flatMap { fn ->
			fn.lines.withIndex().mapNotNull { (i, line) ->
				if (line.trimStart().startsWith("#")) return@mapNotNull null
				val where = "${fn.asId()}:${i + 1}"
				oldDispatchKey.find(line)?.let { return@mapNotNull "$where: inline `${it.groupValues[1]}:` key, 26.3 uses `type:`: ${line.trim().take(120)}" }
				// Not fatal to parse -- the command succeeds -- but the display decodes to air.
				if (oldBlockState.containsMatchIn(line)) "$where: block_state {Name:...}, 26.3 reads {id:...} (the display shows air): ${line.trim().take(120)}"
				else null
			}
		}

	private val itemSummon = Regex("""\bsummon (minecraft:)?item\b(?!_)""")

	/**
	 * An item entity summoned without an `Item` (or with one filled in afterwards) holds an empty
	 * stack, and the game discards it before adding it: "Tried to add entity minecraft:item but it
	 * was marked as removed already". The follow-up `data modify ... Item set from` then finds no
	 * entity -- or, worse, the nearest OTHER item carrying the same tag -- so the item is lost or
	 * overwritten. A Magic Crate looping on exactly this flooded the log with ~1900 warnings a
	 * tick and hit the command limit every tick. Summon with a placeholder
	 * (`{Item:{id:"minecraft:stone",count:1}}`) and overwrite it, as `ra_lib:inventory/drop_item`
	 * does.
	 */
	fun itemSummonsWithoutItem(pack: DataPack): List<String> =
		(pack.functions + pack.generatedFunctions).flatMap { fn ->
			fn.lines.withIndex()
				.filter { (_, line) -> !line.trimStart().startsWith("#") && itemSummon.containsMatchIn(line) && "Item:" !in line.substringAfter("summon") }
				.map { (i, line) -> "${fn.asId()}:${i + 1}: item summoned without an Item: ${line.trim().take(120)}" }
		}

	/**
	 * Every `tellraw` a function reachable from `#minecraft:load` runs must be one of:
	 * - gated on the "Show the load message" setting ([loadMessage] / [LoadMessages.GATE]);
	 * - a deliberate [loadNotice] (a warning shown whatever the setting);
	 * - for `@a[tag=ra.debug]` only: those players asked for debug lines;
	 * - for `@s`: at load that is the server console, not anybody's chat.
	 *
	 * v6.0.1 gated the hub's greeting but every module printed its own "loaded!" line before it,
	 * ungated, so turning the setting off still left eleven lines in chat.
	 *
	 * Calls are followed through `function` and function tags; `schedule` is not followed (a
	 * scheduled function does not run during load), nor is any `function` inside a tellraw, which
	 * is a click event, not a call.
	 */
	fun ungatedLoadMessages(pack: DataPack): List<String> {
		val byId = (pack.functions + pack.generatedFunctions).associateBy { it.asId() }
		val tags = pack.tags.filter { it.type == "function" }.associate { "${it.namespace}:${it.fileName}" to it.values.map { v -> v.name } }
		val seen = mutableSetOf<String>()
		val queue = ArrayDeque(tags["minecraft:load"].orEmpty())
		val bad = mutableListOf<String>()
		while (queue.isNotEmpty()) {
			val ref = queue.removeFirst()
			if (!seen.add(ref)) continue
			if (ref.startsWith("#")) { queue += tags[ref.removePrefix("#")].orEmpty(); continue }
			val fn = byId[ref] ?: continue
			for ((i, raw) in fn.lines.withIndex()) {
				val line = raw.trimStart()
				if (line.startsWith("#")) continue
				if ("tellraw" !in line) {
					if ("schedule " in line) continue
					call.findAll(line).forEach { m -> m.destructured.let { (t, ns, p) -> if ("$" !in p) queue += "$t$ns:$p" } }
					continue
				}
				val ok = line.startsWith(LoadMessages.GATE) || raw in LoadMessages.alwaysShown ||
					Regex("""tellraw @a\[tag=ra\.debug] """).containsMatchIn(line) || Regex("""tellraw @s """).containsMatchIn(line)
				if (!ok) bad += "$ref:${i + 1}: tellraw at load not gated on the load-message setting: ${line.take(120)}"
			}
		}
		return bad
	}

	/**
	 * Every named provider a command references ([namedProvider]) must have its file
	 * ([defineProvider]). An unknown id fails to parse, and Minecraft drops the WHOLE function
	 * that names it. Kore's undefined-reference check does not cover `context_int_provider`.
	 */
	fun undefinedProviders(pack: DataPack): List<String> {
		val defined = pack.contextIntProviders.map { "${it.namespace ?: pack.name}:${it.fileName}" }.toSet()
		return declaredProviders.filter { it !in defined }.sorted()
			.map { "$it: referenced by a /compute but never defined (DataPack.defineProvider)" }
	}
}
