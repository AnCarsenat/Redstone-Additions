package ra.modules.sensors

import ra.core.TextFormat
import ra.core.text
import ra.lib.safe.SafeText.guardProperty
import ra.modules.sensors.SensorsModule.SELECTOR_SETTING
import io.github.ayfri.kore.arguments.types.literals.self
import io.github.ayfri.kore.commands.function
import io.github.ayfri.kore.commands.scoreboard.scoreboard
import io.github.ayfri.kore.commands.tag
import io.github.ayfri.kore.features.recipes.types.key
import io.github.ayfri.kore.features.recipes.types.pattern
import io.github.ayfri.kore.functions.Function
import io.github.ayfri.kore.generated.Items
import ra.core.Ns
import ra.core.Obj
import ra.core.Ra
import ra.core.Storage
import ra.core.block.CustomBlock
import ra.core.block.blockGive
import ra.core.block.blockTick
import ra.core.block.gogglesHeader
import ra.core.block.placeBlock
import ra.core.block.propLine
import ra.core.define
import ra.core.raw
import ra.core.item.loreItem
import ra.core.block.shapedRecipe
import ra.core.block.recipeResult
import ra.core.block.Unlock
import ra.core.block.blockOnBreak
import ra.core.block.dropItem
import ra.core.block.STONE_BREAK_SOUND
import ra.core.blockRegisterMessage
import ra.core.block.placementGuard
import ra.core.block.setOnNew
import ra.core.block.outputShell
import ra.core.block.finishPlacement
import ra.core.Tag
import ra.core.block.forEachMarker

/**
 * Entity Detector: powers its shell while any entity matches its `entity_selector` property.
 * Properties: entity_selector (default `@e[type=minecraft:pig,distance=..5]`).
 */
object EntityDetector {
	val block = CustomBlock(Ns.SENSORS, "entity_detector", "Entity Detector", model = "minecraft:waxed_chiseled_copper")
	val item = block.loreItem {}

	/** Set on the detector while its selector runs, so matches can score it. */
	private const val CHECKING = "ra.checking"

	private val detect = block.fn("detect")
	private val detectMacro = block.fn("detect_macro")

	fun Ra.registerEntityDetector() {
		block(block)
		properties(block) {
			// Pasted into a command every tick: admins only unless the server allows it (see TagAdder).
			text("entity_selector", TextFormat.SELECTOR, adminOnly = true, adminSetting = SELECTOR_SETTING)
		}
		pack.blockRegisterMessage(block)
		pack.blockGive(block)
		pack.shapedRecipe(block.ns, block.id, item.recipeResult(), Unlock(Items.OBSERVER), count = null) {
			pattern("CCC", "ROR", "CCC")
			key("C", Items.COBBLESTONE)
			key("R", Items.REDSTONE)
			key("O", Items.OBSERVER)
		}

		// As bat, at bat position.
		pack.define(block.handlePlacement) {
			placementGuard(block, checkExisting = false)
			// Waxed chiseled copper with a marker (dir_type 0 = non-directional).
			placeBlock(block)
			// Initialize default properties first.
			setOnNew(block, "data.properties", """{entity_selector:"@e[type=minecraft:pig,distance=..5]"}""")
			// Remove ra.new now that setup is complete.
			finishPlacement(block, removePlaceTag = false)
		}

		// Detect entities in range. As the marker, at its position: the selector is stored for the macro.
		pack.define(detect) {
			// Removed first, or a detector missing its selector would run the previous detector's.
			// With none it detects nothing, and its output is switched off like any empty search.
			raw("data remove storage ra:temp entity_selector")
			raw("data modify storage ra:temp entity_selector set from entity @s data.properties.entity_selector")
			raw("execute unless data storage ra:temp entity_selector run return run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 iron_block replace redstone_block")
			// Pasted into the command: an unsafe selector detects nothing (ra_lib:safe/guard).
			guardProperty("entity_selector", TextFormat.SELECTOR, onFail = "return run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 iron_block replace redstone_block")
			function(detectMacro, Storage.TEMP)
		}

		// Macro {entity_selector}. As the marker, at its position.
		pack.define(detectMacro) {
			// Tag self to reference later, reset score.
			tag(self()) { add(CHECKING) }
			scoreboard.players.set(self(), Obj.TEMP, 0)

			// Find matching entities, exclude custom blocks, set the score on the checking marker.
			raw("\$execute at @s as \$(entity_selector) unless entity @s[tag=${Tag.CUSTOM_BLOCK}] run scoreboard players set @e[type=marker,tag=$CHECKING,limit=1] ${Obj.TEMP} 1")

			tag(self()) { remove(CHECKING) }

			// Output redstone signal based on detection.
			outputShell(on = false)
			raw("execute if score @s ${Obj.TEMP} matches 1 at @s run return run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 redstone_block replace iron_block")
		}

		pack.define(block.goggles) { goggles() }

		val onBreak = pack.blockOnBreak(block, drop = { dropItem(item) }, sound = STONE_BREAK_SOUND, cloud = true, afterVanillaKill = { sensorOutputOff() })
		pack.blockTick(block, onBreak) {
			// Check for entities in range.
			forEachMarker(block, detect)
		}
	}

	/** Goggles readout; also the block's display name (see ra:tools/block_name). */
	private fun Function.goggles() {
		gogglesHeader(block, nameY = 1.0)
		propLine("entity_selector", "Target: ", "aqua", y = 0.8)
	}
}
