package ra.lib.transport.rebuild

import ra.api.Settings
import ra.core.Obj
import ra.core.RA_CHAT_PREFIX
import ra.core.Ra
import ra.core.define
import ra.core.raw
import ra.lib.lib
import ra.lib.transport.TrTag

/**
 * The server's maximum network size (#42, option F): a node that would take a network past it
 * stays off every network, and players near it are told why.
 *
 * WHERE IT IS CHECKED. In the rebuild, not at placement, because a node only joins a network in
 * the rebuild: placement sets it on network 0 and rebuild/adopt (or the adoption flood after it)
 * gives it a kept network's number. Checking there counts every way a network grows, including
 * a line of pipes laid faster than the 5-tick debounce, whose later pipes have no network yet at
 * placement time.
 *
 * - **Growing one network**: rebuild/adopt and the adoption flood (rebuild/claim_kept) ask
 *   [check] before giving a node a kept network's number. The count is the record's `nodes` plus
 *   the nodes already added to it in this rebuild (`rb.add.n<id>`, gone with `rb` at the end).
 * - **Two networks meeting**: rebuild/conflict_ids compares the two networks' sizes added together
 *   with the cap before asking for the merge. Over it, the node that made them meet is refused
 *   instead, so they stay two networks. rebuild/spread_kept runs rebuild/meet BEFORE the node claims
 *   its own neighbours, so a refused node never carries anything into the network.
 * - **Networks already over the cap** (the cap was lowered): never taken apart. A rebuild of one
 *   (after a break, or after a load) floods it whole, as before; only adding to it is refused.
 *
 * A refused node loses [TrTag.NODE] and gets [TrTag.REFUSED]: no rebuild sees it, nothing floods
 * through it, machines on it read no network. Breaking it runs net/leave as for any node. It is
 * not retried on its own: break and place it again once the network is smaller or the cap higher.
 *
 * Not covered: a node placed within 5 ticks of a break in the same network is flooded together
 * with that network (both are on network 0 in the same rebuild), without a check. The network
 * can grow past the cap by at most what was placed in those ticks.
 */
object NetCap {
	/** The `ra:settings global` key, on the Networks page (Power & Fluids › Networks, NetworksPage). */
	const val KEY = "max_network_size"
	const val DEFAULT = 10000
	const val MIN = 16

	/**
	 * Highest value the setting accepts. Larger networks work, but a network much over ~1,500
	 * nodes cannot be rebuilt in one tick (#42, option E); raise this when E lands.
	 */
	const val MAX = 10000

	val read = lib("transport/rebuild/net_cap_read")
	val check = lib("transport/rebuild/net_cap")
	val refuse = lib("transport/rebuild/net_cap_refuse")
	val refuseMeeting = lib("transport/rebuild/net_cap_refuse_meeting")

	private const val T = Obj.TR_TMP

	fun Ra.registerNetCap() {
		// Into #max_net. Fails open: a missing or nonsense value reads as the default.
		pack.define(read) {
			raw("execute store result score #max_net $T run function ${Settings.get.asId()} {key:\"$KEY\",default:$DEFAULT}")
			raw("execute unless score #max_net $T matches 1.. run scoreboard players set #max_net $T $DEFAULT")
		}

		// `net_cap {id}`: #cap_ok 1 and one more node counted on network <id> when it has room,
		// #cap_ok 0 when it is full. A record without `nodes` (written before counts existed) counts
		// as empty: fail open.
		pack.define(check) {
			raw("scoreboard players set #cap_ok $T 1")
			raw("scoreboard players set #cap_n $T 0")
			raw("\$execute store result score #cap_n $T run data get storage ra:transport nets.n\$(id).nodes")
			raw("scoreboard players set #cap_a $T 0")
			raw("\$execute store result score #cap_a $T run data get storage ra:transport rb.add.n\$(id)")
			raw("scoreboard players operation #cap_n $T += #cap_a $T")
			raw("execute if score #cap_n $T >= #max_net $T run return run scoreboard players set #cap_ok $T 0")
			raw("scoreboard players add #cap_a $T 1")
			raw("\$execute store result storage ra:transport rb.add.n\$(id) int 1 run scoreboard players get #cap_a $T")
		}

		// As a node being refused, at it: off every network, and say so to the players around it
		// (the placer is one of them: the rebuild runs within 5 ticks of the placement). A refusal,
		// so it is not filtered on the chat notices setting.
		pack.define(refuse) {
			for (tag in listOf(TrTag.NODE, TrTag.CLAIMED, TrTag.FRONTIER, TrTag.WAVE, TrTag.MEETING, TrTag.ROOT)) raw("tag @s remove $tag")
			raw("tag @s add ${TrTag.REFUSED}")
			raw("scoreboard players set @s ${Obj.TR_NET} 0")
			raw(
				"tellraw @a[distance=..16] [$RA_CHAT_PREFIX,{text:\"Not connected: that network would have more than \",color:\"red\"}," +
					"{score:{name:\"#max_net\",objective:\"$T\"},color:\"red\"},{text:\" blocks, the server's maximum network size.\",color:\"red\"}]"
			)
		}

		// `net_cap_refuse_meeting {b}`: refuse the node rebuild/meet is running as, which network
		// <b> counted in this rebuild.
		pack.define(refuseMeeting) {
			raw("scoreboard players set #cap_a $T 0")
			raw("\$execute store result score #cap_a $T run data get storage ra:transport rb.add.n\$(b)")
			raw("scoreboard players remove #cap_a $T 1")
			raw("\$execute store result storage ra:transport rb.add.n\$(b) int 1 run scoreboard players get #cap_a $T")
			raw("execute as @e[type=marker,tag=${TrTag.MEETING},limit=1] at @s run function ${refuse.asId()}")
		}
	}
}
