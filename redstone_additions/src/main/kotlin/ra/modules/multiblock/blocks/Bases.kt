package ra.modules.multiblock.blocks

import io.github.ayfri.kore.arguments.components.item.CustomComponent
import io.github.ayfri.kore.arguments.components.item.customData
import io.github.ayfri.kore.arguments.components.item.entityData
import io.github.ayfri.kore.arguments.components.item.itemModel
import io.github.ayfri.kore.arguments.components.item.itemName
import io.github.ayfri.kore.arguments.maths.Axes
import io.github.ayfri.kore.arguments.maths.vec3
import io.github.ayfri.kore.arguments.numbers.ranges.rangeOrDoubleEnd
import io.github.ayfri.kore.arguments.selector.Sort
import io.github.ayfri.kore.arguments.types.literals.allEntities
import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.execute.execute
import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.kill
import io.github.ayfri.kore.commands.returnRun
import io.github.ayfri.kore.commands.returnValue
import io.github.ayfri.kore.features.recipes.types.RecipeCategory
import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.EntityTypes
import io.github.ayfri.kore.generated.Items
import ra.api.MultiblockLib
import ra.api.Goggles
import ra.api.MultiblockSpec
import ra.api.RaLib
import ra.core.Obj
import ra.core.TagRoute
import ra.core.WrenchCycle
import ra.core.executeReturnRun
import ra.core.block.WRENCH_READOUT
import ra.core.block.gogglesHeader
import ra.core.Ns
import ra.core.Ra
import ra.core.Storage
import ra.core.Tag
import ra.core.block.RecipeResult
import ra.core.block.Unlock
import ra.core.block.killVanillaDrop
import ra.core.block.particleViewersSel
import ra.core.block.shapedRecipe
import ra.core.block.soundListenersSel
import ra.core.define
import ra.core.raMessage
import ra.core.raw
import ra.core.ref
import ra.core.registeredLine
import ra.core.block.PlacementBat

/**
 * Multiblock Bases (`ra_multiblock:blocks/...`): the core block every multiblock is assembled
 * around, one block type in five tiers. Give, placement and break are each one macro function
 * fed with `storage ra:multiblock tier_data.<tier>` (written by ra_multiblock:load); the per-tier
 * functions are thin wrappers so the placement router can list them.
 */
object Bases {
	val baseGive = ref(Ns.MULTIBLOCK, "blocks/base_give")
	val baseHandlePlacement = ref(Ns.MULTIBLOCK, "blocks/base_handle_placement")
	val baseOnBreak = ref(Ns.MULTIBLOCK, "blocks/base_on_break")
	val checkBreak = ref(Ns.MULTIBLOCK, "blocks/check_break")
	val giveAll = ref(Ns.MULTIBLOCK, "blocks/give_all")
	val registerAll = ref(Ns.MULTIBLOCK, "blocks/register_all")

	/** On every base marker, so the module tick can find them all in one selector. */
	const val BASE_TAG = "ra.multiblock_base"

	fun handlePlacement(t: BaseTier) = ref(Ns.MULTIBLOCK, "blocks/${t.dir}/handle_placement")

	fun Ra.registerBases() {
		pack.define(baseGive) { baseGive() }
		pack.define(baseHandlePlacement) { baseHandlePlacement() }
		pack.define(baseOnBreak) { baseOnBreak() }

		pack.define(checkBreak) {
			for (t in BaseTier.all) execute {
				ifCondition { entity(self { tag = t.markerTag }) }
				unlessCondition { block(vec3(), t.block) }
				run { returnRun { function(baseOnBreak, Storage.MULTIBLOCK, t.path) } }
			}
		}

		pack.define(giveAll) {
			for (t in BaseTier.all) function(baseGive, Storage.MULTIBLOCK, t.path)
			raMessage("@s", "Given all multiblock bases!", "green")
		}

		// Announces the bases on load, for anyone wearing ra.debug. One block type with five
		// tiers, so five lines: knowing the module loaded is not the same as knowing which tiers
		// it knows about.
		pack.define(registerAll) {
			for (t in BaseTier.all) registeredLine(t.name)
		}

		for (t in BaseTier.all) {
			// Thin wrapper, delegates to the macro.
			placementHandlers += pack.define(handlePlacement(t)) { function(baseHandlePlacement, Storage.MULTIBLOCK, t.path) }
			recipe(t)
		}
	}

	fun cycleTarget(t: BaseTier) = ref(Ns.MULTIBLOCK, "blocks/${t.dir}/cycle_target")
	fun baseGoggles(t: BaseTier) = ref(Ns.MULTIBLOCK, "blocks/${t.dir}/goggles")
	private fun gogglesTarget(t: BaseTier, spec: MultiblockSpec) = ref(Ns.MULTIBLOCK, "blocks/${t.dir}/goggles_target/${spec.id}")
	private val gogglesProgress = ref(Ns.MULTIBLOCK, "blocks/goggles_progress")

	/** At a base's centre: an assembled structure's marker is right here. */
	private const val ASSEMBLED = "align xyz positioned ~0.5 ~ ~0.5 if entity @e[type=marker,tag=${Tag.MULTIBLOCK},distance=..0.5,limit=1]"

	/**
	 * What depends on the structures each tier can build, so it runs once they have registered:
	 * each tier's property schema with its `target`, the Wrench cycle for it, and the Goggles
	 * readout of an unassembled base.
	 *
	 * `target` (#78): `any` (or absent, as on a base placed before it existed) tries every
	 * structure of the tier, as before; a structure's id makes the wrench try, count and show only
	 * that one. Not written at placement: absent reads as `any`.
	 */
	fun Ra.registerBaseStructures() {
		val byTier = multiblockSpecs.groupBy { it.tier }
		val known = multiblockSpecs.map { it.id }.toSet()
		afterAllParts {
			val late = multiblockSpecs.filter { it.id !in known && BaseTier.all.any { t -> t.tier == it.tier } }
			check(late.isEmpty()) { "multiblocks registered after the Multiblock module, missing from their base's target list: ${late.map { it.id }}" }
		}

		for (t in BaseTier.all) {
			val specs = byTier[t.tier].orEmpty()
			// The tier is what the wrench assembles against; nothing may edit it. Keyed by each
			// tier's own type, multiblock_base.<tier>.
			properties(t.blockTag) {
				text("tier", readonly = true)
				number("tier_level", min = 1, max = 5, readonly = true)
				if (specs.isNotEmpty()) choice("target", listOf("any" to "Any") + specs.map { it.id to it.name }, default = "any")
			}
			goggles += TagRoute(t.markerTag, baseGoggles(t))
			pack.define(baseGoggles(t)) { baseGoggles(t, specs) }
			if (specs.isEmpty()) continue

			wrenchCycle(t.blockTag, WrenchCycle("Target", "target", cycleTarget(t)))
			pack.define(cycleTarget(t)) { cycleTarget(t, specs) }
			for (spec in specs) pack.define(gogglesTarget(t, spec)) {
				function(MultiblockLib.Closest.reset)
				function(MultiblockLib.Closest.spec(spec.id))
				function(MultiblockLib.Closest.info)
				raw("execute if score ${MultiblockLib.Closest.CODE} ${Obj.TEMP} matches -1 run return run function ${Goggles.Billboard.textLine.asId()} {label:\"Target: \",value:\"${spec.name}, nothing built\",color:\"aqua\",suffix:\"\"}")
				raw("data modify storage ra:temp gg.pl set value \"Target: \"")
				function(gogglesProgress)
			}
		}

		// `<label><name> <ok>/<total>`, from storage ra:multiblock closest and #mbc.ok. The numbers
		// go in with `set string`: a text display shows only literal text, not score components.
		pack.define(gogglesProgress) {
			raw("""data modify storage ra:temp gg.line set value {text:"",color:"gray",extra:[{text:""},{text:"",color:"aqua"},{text:" "},{text:"",color:"yellow"},{text:"/"},{text:""}]}""")
			raw("data modify storage ra:temp gg.line.extra[0].text set from storage ra:temp gg.pl")
			raw("data modify storage ra:temp gg.line.extra[1].text set from storage ra:multiblock closest.name")
			raw("execute store result storage ra:temp gg.n int 1 run scoreboard players get ${MultiblockLib.Closest.OK} ${Obj.TEMP}")
			raw("data modify storage ra:temp gg.line.extra[3].text set string storage ra:temp gg.n")
			raw("data modify storage ra:temp gg.line.extra[5].text set string storage ra:multiblock closest.total")
			function(Goggles.Billboard.append)
		}
	}

	/**
	 * As the base marker, at it. An assembled base draws nothing: the structure's own billboard
	 * stands there. Otherwise its name and, for a tier with structures, how far the closest one (or
	 * the target) is built. The count runs here, once per Goggles redraw for a base in a wearer's
	 * range: about 120 block tests for the copper tier.
	 */
	private fun Function.baseGoggles(t: BaseTier, specs: List<MultiblockSpec>) {
		raw("data modify storage ra:temp block_name set value \"${t.name}\"")
		raw("execute if data storage ra:temp name_only run return 0")
		raw("execute $ASSEMBLED run return 0")
		gogglesHeader(t.name)
		if (specs.isEmpty()) return
		for (spec in specs)
			executeReturnRun("if data entity @s data.properties{target:\"${spec.id}\"}", gogglesTarget(t, spec))
		function(MultiblockLib.Closest.tier(t.tier))
		function(MultiblockLib.Closest.info)
		raw("execute if score ${MultiblockLib.Closest.CODE} ${Obj.TEMP} matches -1 run return run function ${Goggles.Billboard.textLine.asId()} {label:\"Closest: \",value:\"nothing built yet\",color:\"gray\",suffix:\"\"}")
		raw("data modify storage ra:temp gg.pl set value \"Closest: \"")
		function(gogglesProgress)
	}

	/** Wrench: the next target, `any` first. As the base marker, at it. */
	private fun Function.cycleTarget(t: BaseTier, specs: List<MultiblockSpec>) {
		val options = listOf("any" to "Any structure") + specs.map { it.id to it.name }
		val k = "#mb_target"
		// Absent reads as `any`, so the first click moves on to the first structure.
		raw("scoreboard players set $k ${Obj.TEMP} 1")
		options.forEachIndexed { i, (id, _) ->
			raw("execute if data entity @s data.properties{target:\"$id\"} run scoreboard players set $k ${Obj.TEMP} ${i + 1}")
		}
		for (i in 1..options.size)
			raw("execute if score $k ${Obj.TEMP} matches $i run data modify entity @s data.properties.target set value \"${options[i % options.size].first}\"")
		for ((id, label) in options)
			raw("""execute if data entity @s data.properties{target:"$id"} run tellraw $WRENCH_READOUT [{text:"[Wrench] ",color:"gold"},{text:"${t.name} builds: ",color:"gray"},{text:"$label",color:"aqua"}]""")
		raw("playsound minecraft:block.lever.click block ${soundListenersSel(10)} ~ ~ ~ 0.6 1.4")
	}

	/** `$(tier)` macro arguments: see [BaseTier.tierDataSnbt]. */
	private fun Function.baseGive() {
		raw("""${'$'}give @s bat_spawn_egg[item_model="$(block_model)",item_name="$(tier_name) Multiblock Base",lore=[{text:"$(lore_text)",color:"gray",italic:false}],custom_data={ra:{multiblock_base:"$(tier)"}},entity_data={id:"minecraft:bat",Tags:["ra","ra.spawned","ra.place.multiblock_base","ra.place.multiblock_base.$(tier)"],${PlacementBat.FLAGS}}]""")
	}

	/** As the spawned bat, at its position. Macro: tier data. */
	private fun Function.baseHandlePlacement() {
		raw("\$execute unless entity @s[tag=ra.place.multiblock_base.$(tier)] run return 0")

		// Place the block (dir_type 0 = no facing).
		raw("\$function ${RaLib.Placement.place.asId()} {block_id:\"$(block_id)\",block_tag:\"$(block_tag)\",dir_type:0}")

		raw("\$data modify entity @e[type=marker,tag=ra.new,distance=..0.5,sort=nearest,limit=1] data.properties.tier set value \"$(tier)\"")
		raw("\$data modify entity @e[type=marker,tag=ra.new,distance=..0.5,sort=nearest,limit=1] data.properties.tier_level set value $(tier_level)")

		// The base tag, for break detection.
		raw("tag @e[type=marker,tag=ra.new,distance=..0.5,sort=nearest,limit=1] add $BASE_TAG")

		raw("\$tag @e[type=marker,tag=ra.custom_block.$(block_tag),tag=ra.new,distance=..0.5] remove ra.new")

		raw("\$playsound $(place_sound) block ${soundListenersSel(16)} ~ ~ ~ $(place_volume) $(place_pitch)")
		raw("particle minecraft:electric_spark ~ ~0.5 ~ 0.3 0.3 0.3 0.05 15 normal ${particleViewersSel()}")

		returnValue(1)
	}

	/** As the base marker, at its position. Macro: tier data. */
	private fun Function.baseOnBreak() {
		killVanillaDrop("$(block_id)")

		// Disassemble any linked multiblock (aligned position + tight distance).
		execute {
			align(Axes.XYZ)
			positioned(vec3(0.5, 0.0, 0.5).relative)
			asTarget(allEntities(limitToOne = true) {
				type = EntityTypes.MARKER
				tag = Tag.MULTIBLOCK
				distance = rangeOrDoubleEnd(0.5)
				sort = Sort.NEAREST
			})
			run { function(MultiblockLib.disassemble) }
		}
		// Ghost blocks the wrench drew for this base.
		function(MultiblockLib.Ghost.clearHere)

		raw("""${'$'}summon item ~ ~ ~ {Item:{id:"minecraft:bat_spawn_egg",count:1,components:{"minecraft:item_model":"$(block_model)","minecraft:item_name":"$(tier_name) Multiblock Base","minecraft:custom_data":{ra:{multiblock_base:"$(tier)"}},"minecraft:entity_data":{id:"minecraft:bat",Tags:["ra","ra.spawned","ra.place.multiblock_base","ra.place.multiblock_base.$(tier)"],${PlacementBat.FLAGS}},"minecraft:lore":[{text:"$(lore_text)",color:"gray",italic:false}]}}}""")

		raw("\$playsound $(break_sound) block ${soundListenersSel(16)} ~ ~ ~ $(break_volume) $(break_pitch)")
		raw("particle minecraft:cloud ~ ~ ~ 0.2 0.2 0.2 0.02 5 normal ${particleViewersSel()}")

		kill(self())
	}

	private fun Ra.recipe(t: BaseTier) {
		// The lore is the NBT list the item stack also uses ([BaseTier.loreNbt]), hence a CustomComponent.
		val result = RecipeResult(Items.BAT_SPAWN_EGG) {
			itemModel(t.blockId.substringAfter(':'), "minecraft")
			itemName(t.name)
			this["lore"] = CustomComponent(t.loreNbt())
			customData(t.customDataNbt())
			entityData(t.entityDataNbt())
		}
		// count = null: the beet recipes left the count out.
		pack.shapedRecipe(Ns.MULTIBLOCK, "${t.tier}_base", result, Unlock(t.unlockedBy), RecipeCategory.MISC, count = null) {
			pattern(t.ringKey.repeat(3), t.ringKey + t.coreKey + t.ringKey, t.ringKey.repeat(3))
			key(t.ringKey, t.ring)
			key(t.coreKey, t.core)
		}
	}
}
