package ra.tools.wrench

import ra.api.MultiblockLib
import ra.api.MultiblockSpec
import ra.api.Tools
import ra.core.Obj
import ra.core.Ra
import ra.core.define
import ra.core.executeReturnRun
import ra.core.executeRun
import ra.core.raw
import ra.multiblocklib.spec.Closest
import ra.tools.tool

/**
 * Wrench RMB on multiblocks: assemble a structure on its base. On one that is already assembled it
 * only says so -- until v6.0.1 it flipped a hidden `enabled` property there, which could leave a
 * structure switched off with nothing on it to show why. Its redstone control is the off switch.
 *
 * WHEN NOTHING ASSEMBLES (#78)
 * The wrench says which structure of the base's tier is closest, in which facing and how many of
 * its blocks are in place, with that structure's own `hint`; or, on a bare base, every structure
 * the tier can build. Then buttons: [Show missing] draws ghost blocks for the closest structure,
 * [Show <name>] for each other one (ra.multiblocklib.spec.Closest). A base whose `target` names a
 * structure (Shift+RMB cycles it) is checked, counted and shown for that one only.
 *
 * The report answers the player's own click, so it goes to that player whatever their chat
 * notice setting, and to nobody else: its buttons are theirs.
 *
 * THE BUTTONS
 * `/trigger ra.wrench set <n>`, n = 100000 + (stamp % 100) * 1000 + show code. The wrench menu's
 * rows use 1..N, far below. The stamp is a counter bumped by every report with buttons, kept on
 * the player and on the base marker ([Tools.Wrench.MB_STAMP]): a click is accepted only from the
 * player's latest report, and acts on the base that report was about, found by its stamp within
 * 32 blocks. Nothing the player types reaches a command; the show code picks one of the generated
 * functions.
 */
object WrenchMultiblock {
	val handleMultiblockBase = tool("wrench/handle_multiblock_base")
	val alreadyAssembled = tool("wrench/already_assembled")
	val tryMultiblock = tool("wrench/try_multiblock")
	/** A [Show] button was clicked. As the player, at the player. */
	val mbAction = tool("wrench/mb_action")
	private val mbShow = tool("wrench/mb_show")
	private val stamp = tool("wrench/mb_stamp")
	private val buttonMissing = tool("wrench/mb_button_missing")

	private fun tryTarget(spec: MultiblockSpec) = tool("wrench/try_target/${spec.id}")
	private fun buttonOther(spec: MultiblockSpec) = tool("wrench/mb_button_other/${spec.id}")
	private fun buttonStart(spec: MultiblockSpec) = tool("wrench/mb_button_start/${spec.id}")

	/** One base block per tier. Every structure is assembled through `try_tier` or the base's target. */
	private class Tier(val name: String, val block: String) {
		val tryAssemble = tool("wrench/try_assemble_$name")
		val report = tool("wrench/mb_report_$name")
		val reportTarget = tool("wrench/mb_report_target_$name")
	}

	private val tiers = listOf(
		Tier("copper", "waxed_copper_block"),
		Tier("iron", "iron_block"),
		Tier("gold", "gold_block"),
		Tier("diamond", "diamond_block"),
		Tier("netherite", "netherite_block"),
	)

	/** At the block-aligned centre of a position: is an assembled multiblock's marker right here? */
	private const val ASSEMBLED = "if entity @e[type=marker,tag=ra.multiblock,distance=..0.5,limit=1,sort=nearest]"

	/** The player who swung the wrench (or clicked a button): Wrench.rmb and [mbAction] tag them. */
	private const val USER = "@a[tag=ra.wrench_user,limit=1]"
	private const val PREFIX = """{text:"[Wrench] ",color:"gold"}"""
	private const val T = Obj.TEMP
	private val STAMP = Tools.Wrench.MB_STAMP
	private const val BASE_TAG = "ra.multiblock_base"

	private val CODE = MultiblockLib.Closest.CODE
	private const val CLOSEST = "storage:\"ra:multiblock\""

	/** The report's buttons: 1 when it runs as a base marker (it has something to stamp). */
	private const val BTN = "#wrm.btn"
	/** 100000 + (stamp % 100) * 1000, the part of a button's number before its show code. */
	private const val BTN_BASE = "#wrm.base"

	fun Ra.registerWrenchMultiblock() {
		// As the multiblock base marker, at its position.
		pack.define(handleMultiblockBase) {
			// align xyz normalizes the position, distance=..0.5 matches only THIS block's marker.
			executeReturnRun("at @s align xyz positioned ~0.5 ~ ~0.5 $ASSEMBLED", alreadyAssembled)
			// Not assembled yet - try to assemble based on tier.
			for (t in tiers) executeRun("if entity @s[tag=ra.custom_block.multiblock_base.${t.name}]", t.tryAssemble)
			// Legacy compatibility: older bases only had tier in NBT properties.
			for (t in tiers) executeRun(
				"unless entity @s[tag=ra.custom_block.multiblock_base.${t.name}] if data entity @s data.properties{tier:\"${t.name}\"}",
				t.tryAssemble,
			)
		}

		// At the multiblock position (block-aligned centre). Returns 1 so the callers stop here
		// instead of trying to assemble the structure a second time.
		pack.define(alreadyAssembled) {
			raw("""tellraw $USER [$PREFIX,{text:"This multiblock is already assembled.",color:"gray"}]""")
			raw("return 1")
		}

		// No custom block found by the wrench: as the player, at the looked-at position.
		// Fallback path: if the marker raycast misses, allow direct block-based interaction.
		pack.define(tryMultiblock) {
			executeReturnRun(ASSEMBLED, alreadyAssembled)
			for (t in tiers) executeReturnRun("if block ~ ~ ~ minecraft:${t.block}", t.tryAssemble)
		}

		pack.define(stamp) {
			raw("scoreboard players add #mb_stamp $STAMP 1")
			raw("scoreboard players operation @s $STAMP = #mb_stamp $STAMP")
			raw("scoreboard players operation $USER $STAMP = #mb_stamp $STAMP")
			raw("scoreboard players operation $BTN_BASE $T = #mb_stamp $STAMP")
			raw("scoreboard players set #wrm.k $T 100")
			raw("scoreboard players operation $BTN_BASE $T %= #wrm.k $T")
			raw("scoreboard players set #wrm.k $T 1000")
			raw("scoreboard players operation $BTN_BASE $T *= #wrm.k $T")
			raw("scoreboard players add $BTN_BASE $T 100000")
			raw("scoreboard players set $BTN $T 1")
		}

		// {code}
		pack.define(buttonMissing) {
			raw("""${'$'}tellraw $USER [{text:"  "},{text:"[Show missing]",color:"yellow",bold:true,hover_event:{action:"show_text",value:"Mark the wrong or missing blocks with ghost blocks for 30 seconds"},click_event:{action:"run_command",command:"/trigger ra.wrench set $(code)"}}]""")
		}

		registerShowAction()

		// The rest is built from the compiled structures, so it waits for all of them.
		afterAllParts {
			val specs = multiblockSpecs.toList()
			for (spec in specs) {
				val hover = "Mark where the ${spec.name}'s blocks go, with ghost blocks for 30 seconds"
				// {code}
				pack.define(buttonOther(spec)) {
					raw("""${'$'}tellraw $USER [{text:"  Or: ",color:"gray"},{text:"[Show ${spec.name}]",color:"yellow",hover_event:{action:"show_text",value:"$hover"},click_event:{action:"run_command",command:"/trigger ra.wrench set $(code)"}}]""")
				}
				pack.define(buttonStart(spec)) {
					raw("""${'$'}tellraw $USER [{text:"  "},{text:"[Show ${spec.name}]",color:"yellow",hover_event:{action:"show_text",value:"$hover"},click_event:{action:"run_command",command:"/trigger ra.wrench set $(code)"}},{text:" ${spec.hint}",color:"gray"}]""")
				}
			}
			for (t in tiers) registerTier(t, specs)
		}
	}

	/** At the base, as its marker (or as the player, on the fallback path). */
	private fun Ra.registerTier(t: Tier, all: List<MultiblockSpec>) {
		val specs = all.filter { it.tier == t.name }

		pack.define(t.tryAssemble) {
			if (specs.isEmpty()) {
				// Anything registered for this tier at run time (an add-on's storage-registered type).
				raw("execute store result score #mb_assembled $T run function ${MultiblockLib.tryTier.asId()} {tier:\"${t.name}\"}")
				raw("execute if score #mb_assembled $T matches 1.. run return 1")
				raw("""tellraw $USER [$PREFIX,{text:"No ${t.name}-tier multiblock matches the structure here.",color:"gray"}]""")
				raw("playsound minecraft:block.note_block.bass block $USER ~ ~ ~ 0.5 0.8")
				return@define
			}
			// A base set to build one structure checks only that one.
			for (spec in specs)
				executeReturnRun("if entity @s[type=marker] if data entity @s data.properties{target:\"${spec.id}\"}", tryTarget(spec))
			// Anything registered for this tier: its compiled specs, then storage-registered types.
			raw("execute store result score #mb_assembled $T run function ${MultiblockLib.tryTier.asId()} {tier:\"${t.name}\"}")
			raw("execute if score #mb_assembled $T matches 1.. run return 1")
			raw("function ${MultiblockLib.Closest.tier(t.name).asId()}")
			raw("function ${MultiblockLib.Closest.info.asId()}")
			raw("return run function ${t.report.asId()}")
		}
		if (specs.isEmpty()) return

		for (spec in specs) pack.define(tryTarget(spec)) {
			raw("data modify storage ra:multiblock type set value \"${spec.id}\"")
			raw("execute store result score #mb_assembled $T run function ${MultiblockLib.tryAssemble.asId()}")
			raw("execute if score #mb_assembled $T matches 1.. run return 1")
			raw("function ${MultiblockLib.Closest.reset.asId()}")
			raw("function ${MultiblockLib.Closest.spec(spec.id).asId()}")
			raw("function ${MultiblockLib.Closest.info.asId()}")
			// Which structure, for the report on a bare base, where `closest` is empty.
			raw("data modify storage ra:wrench mbt set value \"${spec.id}\"")
			raw("return run function ${t.reportTarget.asId()}")
		}

		pack.define(t.report) { report(t, specs, all, target = false) }
		pack.define(t.reportTarget) { report(t, specs, all, target = true) }
	}

	/**
	 * The failure report. At the base, after `closest` (scores and `storage ra:multiblock closest`).
	 * [target]: the base names one structure, in `storage ra:wrench mbt`. Returns 0.
	 */
	private fun io.github.ayfri.kore.functions.Function.report(t: Tier, specs: List<MultiblockSpec>, all: List<MultiblockSpec>, target: Boolean) {
		raw("scoreboard players set $BTN $T 0")
		executeRun("if entity @s[type=marker,tag=$BASE_TAG]", stamp)
		raw("playsound minecraft:block.note_block.bass block $USER ~ ~ ~ 0.5 0.5")
		raw("data remove storage ra:wrench mb")

		val shown = { spec: MultiblockSpec -> if (target) "if data storage ra:wrench {mbt:\"${spec.id}\"}" else "" }

		// Nothing built: what the tier can build (or the target), each with its own button.
		val none = "if score $CODE $T matches -1"
		if (target) {
			for (spec in specs)
				raw("""execute $none ${shown(spec)} run tellraw $USER [$PREFIX,{text:"Nothing of the ${spec.name} is built around this base yet.",color:"red"}]""")
		} else {
			raw("""execute $none run tellraw $USER [$PREFIX,{text:"Nothing is built around this ${t.name} base yet. It can build:",color:"red"}]""")
		}
		for (spec in specs) {
			val i = all.indexOf(spec)
			val cond = "$none ${shown(spec)}".trim()
			raw("execute $cond if score $BTN $T matches 0 run tellraw $USER [{text:\"  ${spec.name}: \",color:\"aqua\"},{text:\"${spec.hint}\",color:\"gray\"}]")
			raw("execute $cond if score $BTN $T matches 1 run scoreboard players set #wrm.c $T ${Closest.autoCode(i)}")
			raw("execute $cond if score $BTN $T matches 1 run scoreboard players operation #wrm.c $T += $BTN_BASE $T")
			raw("execute $cond if score $BTN $T matches 1 store result storage ra:wrench mb.${spec.id}.code int 1 run scoreboard players get #wrm.c $T")
			raw("execute $cond if score $BTN $T matches 1 run function ${buttonStart(spec).asId()} with storage ra:wrench mb.${spec.id}")
		}
		raw("execute $none run data remove storage ra:wrench mbt")
		raw("execute $none run data remove storage ra:wrench mb")
		// `return 0`, not `return run data remove ...`: the report must stop here even when there
		// was nothing to remove.
		raw("execute $none run return 0")

		// The closest structure (or the target) and how far along it is.
		val label = if (target) "Target" else "Closest"
		raw("""tellraw $USER [$PREFIX,{text:"Not assembled. $label: ",color:"red"},{nbt:"closest.name",$CLOSEST,color:"aqua"},{nbt:"closest.where",$CLOSEST,color:"gray"},{text:", ",color:"gray"},{score:{name:"${MultiblockLib.Closest.OK}",objective:"$T"},color:"yellow"},{text:"/",color:"gray"},{nbt:"closest.total",$CLOSEST,color:"yellow"},{text:" blocks in place.",color:"gray"}]""")
		raw("""tellraw $USER [{text:"  "},{nbt:"closest.hint",$CLOSEST,color:"gray"}]""")
		raw("scoreboard players operation #wrm.c $T = $BTN_BASE $T")
		raw("scoreboard players operation #wrm.c $T += $CODE $T")
		// Unreachable with nothing built (returned above); gated anyway, a code of -1 is no button.
		raw("execute if score $BTN $T matches 1 if score $CODE $T matches 1.. store result storage ra:wrench mb.missing.code int 1 run scoreboard players get #wrm.c $T")
		raw("execute if score $BTN $T matches 1 if score $CODE $T matches 1.. run function ${buttonMissing.asId()} with storage ra:wrench mb.missing")
		if (!target) {
			for (spec in specs) {
				val i = all.indexOf(spec)
				val other = "if score $BTN $T matches 1 if score $CODE $T matches 1.. unless data storage ra:multiblock closest{id:\"${spec.id}\"}"
				raw("execute $other run scoreboard players set #wrm.c $T ${Closest.autoCode(i)}")
				raw("execute $other run scoreboard players operation #wrm.c $T += $BTN_BASE $T")
				raw("execute $other store result storage ra:wrench mb.${spec.id}.code int 1 run scoreboard players get #wrm.c $T")
				raw("execute $other run function ${buttonOther(spec).asId()} with storage ra:wrench mb.${spec.id}")
			}
			if (specs.size > 1)
				raw("""tellraw $USER [{text:"  Shift+right-click the base with the Wrench to build only one of them.",color:"dark_gray"}]""")
		} else {
			raw("""tellraw $USER [{text:"  This base builds only this structure. Shift+right-click it with the Wrench to change that.",color:"dark_gray"}]""")
		}
		raw("data remove storage ra:wrench mb")
		raw("data remove storage ra:wrench mbt")
		raw("return 0")
	}

	private fun Ra.registerShowAction() {
		pack.define(mbAction) {
			raw("scoreboard players operation #wrm.a $T = @s ra.wrench")
			raw("scoreboard players set @s ra.wrench 0")
			raw("scoreboard players enable @s ra.wrench")
			// The stamp the button carries, against this player's latest report.
			raw("scoreboard players operation #wrm.s $T = #wrm.a $T")
			raw("scoreboard players remove #wrm.s $T 100000")
			raw("scoreboard players set #wrm.k $T 1000")
			raw("scoreboard players operation #wrm.s $T /= #wrm.k $T")
			raw("scoreboard players operation ${MultiblockLib.Ghost.SHOW} $T = #wrm.a $T")
			raw("scoreboard players operation ${MultiblockLib.Ghost.SHOW} $T %= #wrm.k $T")
			raw("scoreboard players set #wrm.mine $T -1")
			raw("execute if score @s $STAMP matches -2147483648.. run scoreboard players operation #wrm.mine $T = @s $STAMP")
			raw("scoreboard players set #wrm.k $T 100")
			raw("execute if score #wrm.mine $T matches 0.. run scoreboard players operation #wrm.mine $T %= #wrm.k $T")
			raw("""execute unless score #wrm.s $T = #wrm.mine $T run return run tellraw @s [$PREFIX,{text:"That message is out of date. Right-click the base with the Wrench again.",color:"gray"}]""")

			// The way the player looks, as a facing index (north, south, east, west): where a
			// structure goes on a base with nothing built yet. Yaw 0 is south.
			raw("execute store result score #wrm.yaw $T run data get entity @s Rotation[0]")
			raw("scoreboard players set #wrm.k $T 360")
			raw("scoreboard players operation #wrm.yaw $T %= #wrm.k $T")
			val look = MultiblockLib.Ghost.LOOK
			raw("scoreboard players set $look $T 0")
			raw("execute if score #wrm.yaw $T matches 315..359 run scoreboard players set $look $T 1")
			raw("execute if score #wrm.yaw $T matches 0..44 run scoreboard players set $look $T 1")
			raw("execute if score #wrm.yaw $T matches 225..314 run scoreboard players set $look $T 2")
			raw("execute if score #wrm.yaw $T matches 45..134 run scoreboard players set $look $T 3")

			raw("tag @s add ra.wrench_user")
			raw("scoreboard players set #wrm.found $T 0")
			executeRun("as @e[type=marker,tag=$BASE_TAG,distance=..32] if score @s $STAMP = $USER $STAMP at @s", mbShow)
			raw("""execute if score #wrm.found $T matches 0 run tellraw @s [$PREFIX,{text:"That base is gone, or more than 32 blocks away.",color:"gray"}]""")
			raw("tag @s remove ra.wrench_user")
		}

		// As the base marker, at it.
		pack.define(mbShow) {
			raw("scoreboard players set #wrm.found $T 1")
			raw("""execute align xyz positioned ~0.5 ~ ~0.5 $ASSEMBLED run return run tellraw $USER [$PREFIX,{text:"This multiblock is already assembled.",color:"gray"}]""")
			raw("execute store result score #wrm.g $T run function ${MultiblockLib.Ghost.show.asId()}")
			raw("""execute if score #wrm.g $T matches ..-1 run return run tellraw $USER [$PREFIX,{text:"That structure is no longer known. Right-click the base with the Wrench again.",color:"gray"}]""")
			raw("""execute if score #wrm.g $T matches 0 run return run tellraw $USER [$PREFIX,{text:"Every block of the ",color:"gray"},{nbt:"closest.name",$CLOSEST,color:"aqua"},{nbt:"closest.where",$CLOSEST,color:"gray"},{text:" is in place. Right-click the base with the Wrench to assemble it.",color:"gray"}]""")
			raw("""tellraw $USER [$PREFIX,{text:"Marked ",color:"gray"},{score:{name:"#wrm.g",objective:"$T"},color:"yellow"},{text:" missing or wrong blocks of the ",color:"gray"},{nbt:"closest.name",$CLOSEST,color:"aqua"},{nbt:"closest.where",$CLOSEST,color:"gray"},{text:" for 30 seconds.",color:"gray"}]""")
		}
	}
}
