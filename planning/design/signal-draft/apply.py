import os, shutil, sys
# Apply the #47 edits to the source tree. Run from redstone_additions/src/main/kotlin.
here = os.path.dirname(os.path.abspath(__file__))

def edit(path, old, new, count=1):
    s = open(path).read()
    assert s.count(old) == count, (path, old[:60], s.count(old))
    s = s.replace(old, new)
    open(path, "w").write(s)

os.makedirs("ra/modules/wires/signal", exist_ok=True)
shutil.copy(os.path.join(here, "Signal.kt"), "ra/modules/wires/signal/Signal.kt")

# Engine: the class.
edit("ra/lib/transport/Transport.kt",
     '''					this["electric"] = 3
''',
     '''					this["electric"] = 3
					// Signal Cables, Writers and Readers (ra_wires signal/): no contents, capacity 0.
					this["signal"] = 4
''')

# Cable model.
edit("ra/modules/wires/common/ConduitModel.kt",
     '''val WIRE = ConduitModel("ra.wires.wire_display", "ra.wires.electric_node", "orange_concrete", "0.13")
''',
     '''val WIRE = ConduitModel("ra.wires.wire_display", "ra.wires.electric_node", "orange_concrete", "0.13")
/** The Signal Cable: thinner still, in redstone, linked to every signal block beside it. */
val SIGNAL = ConduitModel("ra.wires.signal_display", "ra.wires.signal_node", "redstone_block", "0.09")
''')

edit("ra/modules/wires/common/Common.kt",
     '''			executeRun("if entity @s[tag=ra.custom_block.electric_wire]", Common.updateWireDisplays)
''',
     '''			executeRun("if entity @s[tag=ra.custom_block.electric_wire]", Common.updateWireDisplays)
			executeRun("if entity @s[tag=ra.custom_block.signal_cable]", ra.modules.wires.signal.SignalNetwork.updateDisplays)
''')

edit("ra/modules/wires/blocks/Placement.kt",
     '''			raw("execute if data storage ra:wires spec.electric run tag @s add ra.wires.electric_node")
''',
     '''			raw("execute if data storage ra:wires spec.electric run tag @s add ra.wires.electric_node")
			// The signal blocks: what a Signal Cable draws a link to.
			raw("execute if data storage ra:wires spec.signal run tag @s add ra.wires.signal_node")
''')

edit("ra/modules/wires/blocks/PlacementSpecs.kt",
     '''	// Machines on the once-a-second clock''',
     '''	// Signal networks (signal/Signal.kt): all three are nodes of the `signal` class, holding
	// nothing. `signal` tags the marker ra.wires.signal_node, which a Signal Cable links to.
	"signal_cable" to """{block:"minecraft:conduit[waterlogged=false]",marker:"signal_cable",signal:1b,net:"signal",capacity:0}""",
	"signal_writer" to """{block:"${ra.modules.wires.signal.SignalNetwork.WRITER_BLOCK}",marker:"signal_writer",signal:1b,net:"signal",capacity:0,props:{duration:${ra.modules.wires.signal.SignalNetwork.DEFAULT_DURATION}}}""",
	"signal_reader" to """{block:"minecraft:target",marker:"signal_reader",signal:1b,net:"signal",capacity:0}""",

	// Machines on the once-a-second clock''')

edit("ra/modules/wires/WiresBlocks.kt",
     '''			recipe = WiresRecipe(listOf("IPI", "CBC", "IRI"), listOf("I" to Items.IRON_INGOT, "P" to Items.HEAVY_WEIGHTED_PRESSURE_PLATE, "C" to Items.COPPER_INGOT, "B" to Items.GLASS_BOTTLE, "R" to Items.REDSTONE), Items.HEAVY_WEIGHTED_PRESSURE_PLATE, Criterion.INGREDIENT)),
	)''',
     '''			recipe = WiresRecipe(listOf("IPI", "CBC", "IRI"), listOf("I" to Items.IRON_INGOT, "P" to Items.HEAVY_WEIGHTED_PRESSURE_PLATE, "C" to Items.COPPER_INGOT, "B" to Items.GLASS_BOTTLE, "R" to Items.REDSTONE), Items.HEAVY_WEIGHTED_PRESSURE_PLATE, Criterion.INGREDIENT)),
		// Signal networks (#47). The cable is a wire with redstone in it; the Writer is built round a
		// repeater (it takes a signal in), the Reader round a comparator and a target (it gives one out).
		WiresItem(item("signal_cable", "Signal Cable", "minecraft:red_candle", "minecraft:conduit"),
			lore = listOf("Carries a redstone signal" to "gray", "any distance, without fading" to "gray"),
			recipe = WiresRecipe(listOf("CRC"), listOf("C" to Items.COPPER_INGOT, "R" to Items.REDSTONE), Items.REDSTONE, Criterion.INGREDIENT, count = 8)),
		WiresItem(item("signal_writer", "Signal Writer", "minecraft:repeater", ra.modules.wires.signal.SignalNetwork.WRITER_BLOCK),
			lore = listOf("Puts the redstone level reaching it" to "gray", "on its signal network" to "gray"),
			recipe = WiresRecipe(listOf("CRC", "CKC", "CCC"), listOf("C" to Items.COPPER_INGOT, "R" to Items.REDSTONE, "K" to Items.REPEATER), Items.REPEATER, Criterion.INGREDIENT)),
		WiresItem(item("signal_reader", "Signal Reader", "minecraft:target", "minecraft:target"),
			lore = listOf("Gives out its signal network's" to "gray", "level as redstone" to "gray"),
			recipe = WiresRecipe(listOf("CRC", "CKC", "CTC"), listOf("C" to Items.COPPER_INGOT, "R" to Items.REDSTONE, "K" to Items.COMPARATOR, "T" to Items.TARGET), Items.COMPARATOR, Criterion.INGREDIENT)),
	)''')

edit("ra/modules/wires/WiresBlocks.kt",
     '''		"tesla_coil", "spout", "water_wheel", "air_charger",
	)''',
     '''		"tesla_coil", "spout", "water_wheel", "air_charger",
		"signal_cable", "signal_writer", "signal_reader",
	)''')

edit("ra/modules/wires/WiresModule.kt",
     '''		DivingItems, AirTank,
	)''',
     '''		DivingItems, AirTank,
		SignalNetwork,
	)''')
edit("ra/modules/wires/WiresModule.kt",
     '''import ra.modules.wires.readout.Readout
''',
     '''import ra.modules.wires.readout.Readout
import ra.modules.wires.signal.SignalNetwork
''')

edit("ra/modules/wires/Lifecycle.kt",
     '''			scoreboard.objectives.add("ra.wires.tmp2")
''',
     '''			scoreboard.objectives.add("ra.wires.tmp2")
			with(SignalNetwork) { objectives() }
''')
edit("ra/modules/wires/Lifecycle.kt",
     '''			function(MachineClock.tick)
		}''',
     '''			function(MachineClock.tick)
			function(SignalNetwork.tick)
		}''')
edit("ra/modules/wires/Lifecycle.kt",
     '''import ra.modules.wires.readout.Readout.resetFlag
''',
     '''import ra.modules.wires.readout.Readout.resetFlag
import ra.modules.wires.signal.SignalNetwork
''')

edit("ra/advancements/ResourceTrees.kt",
     '''	egg("ra_wires", "solar_panel", "Solar Panel", Items.DAYLIGHT_DETECTOR, TRUE),
''',
     '''	egg("ra_wires", "signal_cable", "Signal Cable", Items.RED_CANDLE, TRUE),
	egg("ra_wires", "signal_reader", "Signal Reader", Items.TARGET, TRUE),
	egg("ra_wires", "signal_writer", "Signal Writer", Items.REPEATER, TRUE),
	egg("ra_wires", "solar_panel", "Solar Panel", Items.DAYLIGHT_DETECTOR, TRUE),
''')
print("applied")
