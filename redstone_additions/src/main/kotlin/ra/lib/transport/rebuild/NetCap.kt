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
 * ONLY NEW NODES ARE REFUSED. net/join and net/rejoin tag a node [TrTag.NEW]; the end of the
 * rebuild that gives it a network removes the tag. A node without it (one of a network a rebuild
 * took apart, even a rebuild cut short by the command limit, or one placed before 6.0.4) is
 * counted but never refused.
 *
 * - **Growing one network**: rebuild/adopt and the adoption flood (rebuild/claim_kept) ask
 *   [check] before giving a new node a kept network's number. The count is the record's `nodes`
 *   plus the nodes already added to it in this rebuild (`rb.add.n<id>`, gone with `rb` at the
 *   end). adopt only joins through a node that was already in the network, never through one
 *   adopted just before (which might still be refused); the flood takes such nodes in, checked.
 * - **Networks meeting**: rebuild/spread_kept runs rebuild/meet BEFORE the node claims its own
 *   neighbours. rebuild/conflict_ids adds up every network it touches, once each, onto #cap_m,
 *   the total of every network asked to merge in this rebuild (so A-B and B-C met in one rebuild
 *   count as one merge). rebuild/meet_settle then asks for the merge, or, past the cap, refuses
 *   the node and asks for nothing: they stay apart, and the node never carried anything into any
 *   of them. Two unrelated merges made in the same rebuild (within 5 ticks) are counted together,
 *   so the second can be refused although it alone would fit.
 * - **Networks already over the cap** (the cap was lowered): never taken apart. A rebuild of one
 *   (after a break, or after a load) floods it whole, as before; only adding to it is refused.
 *
 * IN THE SHADOW (rebuild/Job.kt). A rebuild is a job over several ticks. The counts read the live
 * records plus `rb.add` (kept for the whole job), so they see every node the job has added so far.
 * During the flood a refused node only gets `ra.tr.next` -1 ([refuse]): nothing claims it or
 * floods through it. The job's commit applies the refusal ([refuseNow]); a job stopped before its
 * commit refuses nobody, and the next job decides again.
 *
 * A refused node loses [TrTag.NODE] and gets [TrTag.REFUSED]: no rebuild sees it, nothing floods
 * through it, machines on it read no network, and the blocks that re-enrol nodes without
 * [TrTag.NODE] skip it. Breaking it runs net/leave as for any node. It is not retried on its own:
 * place it again (or turn a switch off and on) once the network is smaller or the cap higher.
 *
 * Not covered, so a network can pass the cap:
 * - Nodes placed within 5 ticks of a break or a load in the network they join (or in a network
 *   a new node joins to a kept one): the network is taken apart and flooded whole, unchecked.
 *   (Nodes placed while a job runs are not part of it: the next job takes them in, checked.)
 * - A brand-new network: nodes that touch no kept network are flooded fresh, unchecked, so a line
 *   longer than the cap laid within 5 ticks forms one network.
 * - A record written before node counts existed (no `nodes`) counts as empty until a break or a
 *   load rebuilds it.
 * - A meeting through a node that is not new merges, whatever the total.
 */
object NetCap {
	/** The `ra:settings global` key, on the Networks page (Power & Fluids › Networks, NetworksPage). */
	const val KEY = "max_network_size"
	const val DEFAULT = 10000
	const val MIN = 16

	/**
	 * Highest value the setting accepts. Since the rebuild is spread over ticks (#42, option E,
	 * rebuild/Job.kt) a network of any size is flooded within the per-tick budget, but its commit
	 * still runs in one tick at about two commands and one `execute as` fork a node, and
	 * `max_command_forks` is 65,536 too. Raise this only after timing a commit of that size in game.
	 */
	const val MAX = 10000

	val read = lib("transport/rebuild/net_cap_read")
	val check = lib("transport/rebuild/net_cap")
	val count = lib("transport/rebuild/net_cap_count")
	val refuse = lib("transport/rebuild/net_cap_refuse")
	val refuseNow = lib("transport/rebuild/net_cap_refuse_now")
	val refuseMeeting = lib("transport/rebuild/net_cap_refuse_meeting")

	private const val T = Obj.TR_TMP

	/**
	 * Lists kept network <id> on `rb.kept` the first time a node is added to it in this job, so the
	 * commit knows which kept records to add nodes to (rebuild/commit_net). Before rb.add.n<id> is
	 * written: that is what "the first time" is read from.
	 */
	private fun io.github.ayfri.kore.functions.Function.keep() =
		raw("\$execute unless data storage ra:transport rb.add.n\$(id) run data modify storage ra:transport rb.kept append value \$(id)")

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
			keep()
			raw("\$execute store result storage ra:transport rb.add.n\$(id) int 1 run scoreboard players get #cap_a $T")
		}

		// `net_cap_count {id}`: one more node on network <id>, with no check. For a node that is
		// never refused (not ra.tr.new), so later checks in the same rebuild still see it.
		pack.define(count) {
			raw("scoreboard players set #cap_a $T 0")
			raw("\$execute store result score #cap_a $T run data get storage ra:transport rb.add.n\$(id)")
			raw("scoreboard players add #cap_a $T 1")
			keep()
			raw("\$execute store result storage ra:transport rb.add.n\$(id) int 1 run scoreboard players get #cap_a $T")
		}

		// As a node being refused, during the flood: `ra.tr.next` -1, so nothing claims it and nothing
		// floods through it. The refusal itself waits for the commit (net_cap_refuse_now): until
		// then the node is as it was, and a job that is stopped before its commit refuses nobody.
		pack.define(refuse) {
			raw("scoreboard players set @s ${Obj.TR_NEXT} -1")
			for (tag in listOf(TrTag.FRONTIER, TrTag.WAVE, TrTag.CLAIMED)) raw("tag @s remove $tag")
		}

		// At the commit, as a node refused during the flood, at it: off every network, and say so
		// to the players around it (the placer is usually one of them). A refusal, so it is not
		// filtered on the chat notices setting.
		pack.define(refuseNow) {
			for (tag in listOf(TrTag.NODE, TrTag.NEW, TrTag.CLAIMED, TrTag.FRONTIER, TrTag.WAVE, TrTag.ROOT)) raw("tag @s remove $tag")
			raw("tag @s add ${TrTag.REFUSED}")
			raw("scoreboard players set @s ${Obj.TR_NET} 0")
			raw(
				"tellraw @a[distance=..16] [$RA_CHAT_PREFIX,{text:\"Not connected: that network would have more than \",color:\"red\"}," +
					"{score:{name:\"#max_net\",objective:\"$T\"},color:\"red\"},{text:\" blocks, the server's maximum network size.\",color:\"red\"}]"
			)
		}

		// `net_cap_refuse_meeting {a}`: as a new node of network <a> that would join it to others
		// past the cap. Network <a> counted it in this rebuild (net_cap): uncount it, then refuse it.
		pack.define(refuseMeeting) {
			raw("scoreboard players set #cap_a $T 0")
			raw("\$execute store result score #cap_a $T run data get storage ra:transport rb.add.n\$(a)")
			raw("scoreboard players remove #cap_a $T 1")
			raw("\$execute store result storage ra:transport rb.add.n\$(a) int 1 run scoreboard players get #cap_a $T")
			raw("function ${refuse.asId()}")
		}
	}
}
