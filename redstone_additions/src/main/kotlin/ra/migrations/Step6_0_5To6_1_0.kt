package ra.migrations

import ra.core.Obj
import ra.core.raw
import ra.modules.interactive.BlockBreaker

/**
 * 6.0.5 -> 6.1.0.
 *
 * The world part is a list of actions, one per change: add yours as one more call in `world { }`
 * (a second `world { }` fails the build). An action must not `return` (that would end the whole
 * step and skip the actions after it); guard each line with `execute if/unless` instead.
 */
internal val m6_0_5 = migration("6.0.5", "6.1.0") {
	world {
		// The Block Breaker and Block Placer fire once per pulse now (#263, #264): their server
		// default interval goes with their `cooldown` property.
		raw("data remove storage ra:settings global.props.block_breaker.cooldown")
		raw("data remove storage ra:settings global.props.block_placer.cooldown")
	}

	for (type in listOf("block_breaker", "block_placer")) entity(type) {
		raw("data remove entity @s data.properties.cooldown")
		raw("scoreboard players reset @s ${Obj.COOLDOWN}")
	}

	// A breaker powered right now is past its rising edge: it waits for the next pulse instead of
	// breaking once on the first tick of 6.1.0.
	entity("block_breaker") {
		raw("execute at @s if block ~ ~ ~ minecraft:dispenser[triggered=true] run tag @s add ${BlockBreaker.POWERED}")
	}
}
