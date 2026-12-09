package ra.lib.transport.rebuild

import ra.core.Obj
import ra.core.Ra
import ra.core.define
import ra.core.raw
import ra.lib.lib
import ra.lib.transport.TrTag

/**
 * Assigning networks, in the shadow: one seed per connected component, flooded breadth-first,
 * a budget of nodes per tick (rebuild/Job.kt).
 *
 * IN THE SHADOW (#42, option E). Every function here writes the network a node WILL have to
 * `ra.tr.next`, and leaves `ra.tr.net`, the root tags and every record alone. The job's commit
 * copies `ra.tr.next` over in one tick. Until then the networks being rebuilt keep working exactly
 * as they were, however many ticks the flood takes.
 *
 * Which nodes take part: those tagged [TrTag.JOB] (the nodes of the networks the job took in, and
 * the nodes that had no network when it started). `ra.tr.next` 0 is "not reached yet", -1
 * "refused for the maximum network size" (applied at the commit), 1.. a network. Every other node
 * -- a kept network's, or one placed while the job runs -- has no `ra.tr.next` and is read through
 * `ra.tr.net` as before.
 */
internal object Flood {
	val assignNext = lib("transport/rebuild/assign_next")
	val seed = lib("transport/rebuild/seed")
	val seedInherit = lib("transport/rebuild/seed_inherit")
	val seedInheritId = lib("transport/rebuild/seed_inherit_id")
	val nextId = lib("transport/rebuild/next_id")
	val resetNet = lib("transport/rebuild/reset_net")
	val expand = lib("transport/rebuild/expand")
	val expandWave = lib("transport/rebuild/expand_wave")
	val spread = lib("transport/rebuild/spread")
	val claim = lib("transport/rebuild/claim")
	val nextIdCheck = lib("transport/rebuild/next_id_check")
	val adopt = lib("transport/rebuild/adopt")
	val meet = lib("transport/rebuild/meet")
	val conflict = lib("transport/rebuild/conflict")
	val conflictNext = lib("transport/rebuild/conflict_next")
	val conflictIds = lib("transport/rebuild/conflict_ids")
	val meetSettle = lib("transport/rebuild/meet_settle")
	val meetPend = lib("transport/rebuild/meet_pend")
	val spreadKept = lib("transport/rebuild/spread_kept")
	val claimKept = lib("transport/rebuild/claim_kept")

	private const val T = Obj.TR_TMP
	private const val NX = Obj.TR_NEXT

	/**
	 * The six face neighbours, in one selector (#42, option D2). Every node marker sits at its
	 * block's centre (placement summons it there, and the 6.0.1 migration and the wires load
	 * straighten older ones), so a face neighbour is exactly 1 block away and the nearest diagonal
	 * one about 1.41: `distance=0.5..1.1` takes the six faces and nothing else. The lower bound
	 * leaves out the node itself. The rebuild ran one `positioned ~1 ~ ~ as @e[distance=..0.75]`
	 * per face before 6.0.4, six selectors where one does; a node of another pack that joins with
	 * its marker off its block's centre must centre it first.
	 */
	private const val FACES = "type=marker,distance=0.5..1.1"

	/** A job node not reached yet. */
	private val unreached = "@e[type=marker,tag=${TrTag.JOB},scores={$NX=0},limit=1]"
	private val frontier = "@e[type=marker,tag=${TrTag.FRONTIER},limit=1]"
	private val wave = "@e[type=marker,tag=${TrTag.WAVE}]"

	fun Ra.registerFlood() {
		// Internal: flood what is under way, then seed a new network on the next node not reached
		// yet, flood it, and repeat until every job node has one or the tick's budget is spent. The
		// frontier tags stay on the markers, so the next tick goes on from where this one stopped.
		// With nothing left, the job moves on to its commit.
		//
		// OLD ROOTS GO FIRST
		// Seeding at the root of a network the job took in is what lets rebuild/seed give the
		// component that network's number back. Doing all of those before any new component is
		// seeded also means every inherited number is claimed before the counter issues a fresh one.
		pack.define(assignNext) {
			raw("function ${expand.asId()}")
			raw("execute if entity $frontier run return 0")
			raw("execute if score #job_budget $T matches ..0 run return 0")
			raw("execute unless entity $unreached run return run data modify storage ra:transport job.phase set value \"commit\"")
			raw("execute as @e[type=marker,tag=${TrTag.JOB},tag=${TrTag.SCOPE},tag=${TrTag.ROOT},scores={$NX=0},limit=1] run function ${seed.asId()}")
			raw("execute unless entity $frontier as $unreached run function ${seed.asId()}")
			raw("scoreboard players remove #job_budget $T 1")
			raw("function ${assignNext.asId()}")
		}

		// Internal: start a new network at this node. The seed is tagged ra.tr.fresh; the commit
		// makes it the network's root and writes its record.
		//
		// A NETWORK KEEPS ITS NUMBER
		// Ids used to be handed out 1, 2, 3... on every rebuild, so they said nothing about
		// identity: break one run and every run numbered above it slid down one. So a component
		// seeded at the root of a network the job took in inherits that network's number, once
		// (rb.inh: a network with two roots gives its number to one component only), and anything
		// genuinely new takes the next number the counter has never issued.
		pack.define(seed) {
			raw("scoreboard players set #next_net $T 0")
			raw("execute if entity @s[tag=${TrTag.ROOT},tag=${TrTag.SCOPE}] run function ${seedInherit.asId()}")
			raw("execute if score #next_net $T matches ..0 run function ${nextId.asId()}")
			raw("scoreboard players operation #net_seq $T > #next_net $T")
			raw("scoreboard players operation @s $NX = #next_net $T")
			for (tag in listOf(TrTag.FRONTIER, TrTag.CLAIMED, TrTag.FRESH)) raw("tag @s add $tag")
		}

		// Internal: as an old root, #next_net = its network, unless another root of it already took it.
		pack.define(seedInherit) {
			raw("execute store result storage ra:transport rb.si.id int 1 run scoreboard players get @s ${Obj.TR_NET}")
			raw("function ${seedInheritId.asId()} with storage ra:transport rb.si")
		}

		// `seed_inherit_id {id}`, internal.
		pack.define(seedInheritId) {
			raw("\$execute if data storage ra:transport rb.inh.n\$(id) run return 0")
			raw("\$data modify storage ra:transport rb.inh.n\$(id) set value 1b")
			raw("scoreboard players operation #next_net $T = @s ${Obj.TR_NET}")
		}

		// Internal: hand out an id no network has ever had. The counter only ever goes up, and it
		// is never reset, so a number that has been retired stays retired.
		//
		// A number that still has a record is skipped as well. The records of the networks the job
		// took in are still there while it floods (they go at the commit), so a fresh number is
		// never one of theirs; nor one of a network out of view, or one from a world older than
		// #net_seq.
		pack.define(nextId) {
			raw("scoreboard players add #net_seq $T 1")
			raw("scoreboard players operation #next_net $T = #net_seq $T")
			raw("execute store result storage ra:transport rb.nid.id int 1 run scoreboard players get #net_seq $T")
			raw("function ${nextIdCheck.asId()} with storage ra:transport rb.nid")
		}

		// `next_id_check {id}`, internal: try the next number if this one is taken.
		pack.define(nextIdCheck) {
			raw("\$execute if data storage ra:transport nets.n\$(id) run function ${nextId.asId()}")
		}

		// `reset_net {id}`, internal: a new network's record, empty. Written by the commit, after the
		// records of the networks taken apart are gone (one of them may have had this number).
		// amounts and media start empty rather than absent, so nothing downstream has to tell
		// "no breakdown yet" apart from "migrated and holding nothing".
		pack.define(resetNet) {
			raw("\$data modify storage ra:transport nets.n\$(id) set value {amount:0,capacity:0,nodes:0,amounts:{},media:[]}")
		}

		// Internal: breadth-first flood out of the frontier, as far as the tick's budget goes. A wave
		// is cut to what the budget still allows (expand_wave's limit) and the rest of the frontier
		// waits for the next tick: a flood fill finds the same components in any order. Each node
		// spread costs [Job.FLOOD_COST] budget units (#job_cost).
		pack.define(expand) {
			raw("execute unless entity $frontier run return 0")
			raw("execute if score #job_budget $T matches ..0 run return 0")
			raw("scoreboard players operation #lim $T = #job_budget $T")
			raw("scoreboard players operation #lim $T /= #job_cost $T")
			raw("execute if score #lim $T matches ..0 run scoreboard players set #lim $T 1")
			raw("execute store result storage ra:transport rb.lim.n int 1 run scoreboard players get #lim $T")
			raw("function ${expandWave.asId()} with storage ra:transport rb.lim")
			raw("tag $wave remove ${TrTag.FRONTIER}")
			raw("execute store result score #w $T if entity $wave")
			raw("scoreboard players operation #job_done $T += #w $T")
			raw("scoreboard players operation #w $T *= #job_cost $T")
			raw("scoreboard players operation #job_budget $T -= #w $T")
			raw("execute as $wave at @s run function ${spread.asId()}")
			raw("tag $wave remove ${TrTag.WAVE}")
			raw("function ${expand.asId()}")
		}

		// `expand_wave {n}`, internal: the next n frontier nodes make up this wave.
		pack.define(expandWave) {
			raw("\$tag @e[type=marker,tag=${TrTag.FRONTIER},limit=\$(n)] add ${TrTag.WAVE}")
		}

		// Internal: claim the six face neighbours of this node for the network this node will be in.
		//
		// Networks never merge across classes: a fluid network and an item network can run through
		// the same block space without touching. The class is compared as a score rather than
		// branching on a tag per class, so adding another kind of network costs nothing here.
		//
		// The number claimed into is this node's own, not "the network being seeded": the first
		// flood of a job runs out of every adopted node at once (rebuild/adopt), each carrying the
		// number of the network it joins.
		pack.define(spread) {
			// Only a node with a network spreads one: a frontier tag on a node without one (a cut
			// tick, a refused node) would otherwise hand out network 0.
			raw("execute unless score @s $NX matches 1.. run return 0")
			// The adoption flood (kept networks taking in new nodes) has its own copy, which checks
			// meetings first and the maximum network size on every claim. The fresh floods do not
			// need either and stay as cheap as before.
			raw("execute if score #meet $T matches 1 run return run function ${spreadKept.asId()}")
			raw("scoreboard players operation #cur_class $T = @s ${Obj.TR_CLASS}")
			raw("scoreboard players operation #cur_net $T = @s $NX")
			raw(
				"execute as @e[$FACES,tag=${TrTag.JOB},scores={$NX=0}] " +
					"if score @s ${Obj.TR_CLASS} = #cur_class $T run function ${claim.asId()}"
			)
		}

		// Internal: [spread] during the adoption flood. rebuild/meet runs FIRST, so a node refused
		// for joining networks past the maximum size (NetCap) has claimed nothing yet and carries
		// nothing into any of them. Meeting first changes nothing else: meet only looks at
		// neighbours that already have a network, and claim only takes neighbours that have none.
		pack.define(spreadKept) {
			raw("scoreboard players operation #cur_class $T = @s ${Obj.TR_CLASS}")
			raw("scoreboard players operation #cur_net $T = @s $NX")
			raw("scoreboard players set #met $T 0")
			raw("scoreboard players operation #cap_m0 $T = #cap_m $T")
			raw("data remove storage ra:transport rb.mq")
			raw("data remove storage ra:transport rb.mnew")
			raw("function ${meet.asId()}")
			raw("execute if score #met $T matches 1 run function ${meetSettle.asId()}")
			raw("execute unless score @s $NX matches 1.. run return 0")
			raw(
				"execute as @e[$FACES,tag=${TrTag.JOB},scores={$NX=0}] " +
					"if score @s ${Obj.TR_CLASS} = #cur_class $T run function ${claimKept.asId()}"
			)
		}

		// Internal: [claim] into a kept network, as the neighbour not reached yet. A new node
		// (ra.tr.new) is counted against the maximum network size (NetCap) and refused when the
		// network is full. Any other node (one of a network this job took apart) is counted but
		// never refused: it was already part of a network, and an existing network is never cut
		// down to the cap.
		pack.define(claimKept) {
			raw("execute store result storage ra:transport rb.ck.id int 1 run scoreboard players get #cur_net $T")
			raw("execute unless entity @s[tag=${TrTag.NEW}] run function ${NetCap.count.asId()} with storage ra:transport rb.ck")
			raw("execute unless entity @s[tag=${TrTag.NEW}] run return run function ${claim.asId()}")
			raw("function ${NetCap.check.asId()} with storage ra:transport rb.ck")
			raw("execute if score #cap_ok $T matches 0 run return run function ${NetCap.refuse.asId()}")
			raw("function ${claim.asId()}")
		}

		// Internal: add a neighbour not reached yet to the network being flooded.
		pack.define(claim) {
			raw("scoreboard players operation @s $NX = #cur_net $T")
			raw("tag @s add ${TrTag.FRONTIER}")
			raw("tag @s add ${TrTag.CLAIMED}")
		}

		// Internal: as a job node not reached yet, at it. Join a KEPT network of its own
		// class found on one of its six sides, if any: a network this job is not rebuilding (its
		// nodes are not tagged ra.tr.job), read through `ra.tr.net`. Not through a job node adopted
		// just before: that one may still be refused (NetCap), and this one would be left in a
		// network it does not touch. The flood out of that node (rebuild/spread_kept) takes this
		// one in afterwards, checked the same way.
		//
		// This is how a network the job is not taking apart still grows: the new node is counted
		// into the existing record at the commit, and nothing else about that network is
		// recounted. It is the reason extending a network that runs out of view is safe, and the
		// reason placing a pipe does not cost a pass over every other pipe.
		//
		// Runs for every job node before any fresh network is seeded, so a node that touches a
		// kept network can never end up in a fresh one beside it.
		pack.define(adopt) {
			raw("scoreboard players operation #cur_class $T = @s ${Obj.TR_CLASS}")
			raw("scoreboard players set #adopt $T 0")
			// Every matching neighbour writes #adopt, so the last one found wins. Which kept network
			// a node touching two of them joins does not matter: the adoption flood out of it
			// (rebuild/meet) finds the other one and asks for the two to be merged.
			raw(
				"execute as @e[$FACES,tag=${TrTag.NODE},tag=!${TrTag.JOB},scores={${Obj.TR_NET}=1..}] " +
					"if score @s ${Obj.TR_CLASS} = #cur_class $T run scoreboard players operation #adopt $T = @s ${Obj.TR_NET}"
			)
			raw("execute if score #adopt $T matches 0 run return 0")
			// The maximum network size (NetCap): a new node is counted, and refused when the network
			// is full. Any other node is counted and never refused (see claim_kept).
			raw("execute store result storage ra:transport rb.ck.id int 1 run scoreboard players get #adopt $T")
			raw("execute unless entity @s[tag=${TrTag.NEW}] run function ${NetCap.count.asId()} with storage ra:transport rb.ck")
			raw("execute if entity @s[tag=${TrTag.NEW}] run function ${NetCap.check.asId()} with storage ra:transport rb.ck")
			raw("execute if entity @s[tag=${TrTag.NEW}] if score #cap_ok $T matches 0 run return run function ${NetCap.refuse.asId()}")
			raw("scoreboard players operation @s $NX = #adopt $T")
			raw("tag @s add ${TrTag.FRONTIER}")
			raw("tag @s add ${TrTag.CLAIMED}")
		}

		// Internal: as a node flooded out of an adopted one, at it (only while #meet is 1). A
		// neighbour of the same class in a DIFFERENT network means two kept networks now touch --
		// a pipe was laid between them. The neighbour is a kept network's own node (`ra.tr.net`) or
		// a job node already adopted into another kept network (`ra.tr.next`). They cannot simply
		// be merged here: a kept network may have nodes out of view that would keep the old number.
		// Both go on `pending` and #conflict makes the next job start straight away, with the two
		// in scope: whichever is wholly in view is taken apart and the other adopts it (both, if
		// both are, and they merge as fresh). Fresh networks never need this: they are seeded only
		// after adoption, from nodes no kept network touches.
		pack.define(meet) {
			raw(
				"execute as @e[$FACES,tag=${TrTag.NODE},tag=!${TrTag.JOB},scores={${Obj.TR_NET}=1..}] " +
					"if score @s ${Obj.TR_CLASS} = #cur_class $T unless score @s ${Obj.TR_NET} = #cur_net $T run function ${conflict.asId()}"
			)
			raw(
				"execute as @e[$FACES,tag=${TrTag.JOB},scores={$NX=1..}] " +
					"if score @s ${Obj.TR_CLASS} = #cur_class $T unless score @s $NX = #cur_net $T run function ${conflictNext.asId()}"
			)
		}

		// Internal: as a kept network's node found by meet.
		pack.define(conflict) {
			raw("scoreboard players set #met $T 1")
			raw("execute store result storage ra:transport rb.c.a int 1 run scoreboard players get @s ${Obj.TR_NET}")
			raw("function ${conflictIds.asId()} with storage ra:transport rb.c")
		}

		// Internal: as a job node adopted into another kept network, found by meet.
		pack.define(conflictNext) {
			raw("scoreboard players set #met $T 1")
			raw("execute store result storage ra:transport rb.c.a int 1 run scoreboard players get @s $NX")
			raw("function ${conflictIds.asId()} with storage ra:transport rb.c")
		}

		// `conflict_ids {a}`, internal: note network <a> as one the meeting node touches, once, and
		// add its size (record `nodes` plus what this job added) to #cap_m. Nothing is asked for
		// until rebuild/meet_settle has seen every neighbour.
		//
		// #cap_m is the total of every network asked to merge in this whole job, not only of this
		// node's: two meetings in one job can chain (a node joins A to B, another B to C), and the
		// next job merges them all at once. Counting them together keeps the result under the cap.
		// It can refuse a second, unrelated merge made in the same job.
		pack.define(conflictIds) {
			raw("\$execute if data storage ra:transport rb.mseen.n\$(a) run return 0")
			raw("\$execute if data storage ra:transport rb.mnew.n\$(a) run return 0")
			raw("\$data modify storage ra:transport rb.mnew.n\$(a) set value 1b")
			raw("\$data modify storage ra:transport rb.mq append value \$(a)")
			for (path in listOf("nets.n\$(a).nodes", "rb.add.n\$(a)")) {
				raw("scoreboard players set #cap_a $T 0")
				raw("\$execute store result score #cap_a $T run data get storage ra:transport $path")
				raw("scoreboard players operation #cap_m $T += #cap_a $T")
			}
		}

		// Internal: as a node of the adoption flood that touches other kept networks, once meet has
		// listed them. Its own network is counted too, then either all of them are asked to merge
		// (`pending`, and #conflict makes the next job start at once), or, past the maximum network
		// size, this node is refused and nothing is asked for, so they stay apart. Only a new node
		// (ra.tr.new) is refused; any other merges as before, even past the cap.
		pack.define(meetSettle) {
			raw("execute store result storage ra:transport rb.c.a int 1 run scoreboard players get #cur_net $T")
			raw("function ${conflictIds.asId()} with storage ra:transport rb.c")
			raw("scoreboard players set #cap_no $T 0")
			raw("execute if score #cap_m $T > #max_net $T if entity @s[tag=${TrTag.NEW}] run scoreboard players set #cap_no $T 1")
			raw("execute if score #cap_no $T matches 1 run scoreboard players operation #cap_m $T = #cap_m0 $T")
			raw("execute if score #cap_no $T matches 1 run return run function ${NetCap.refuseMeeting.asId()} with storage ra:transport rb.c")
			raw("data modify storage ra:transport rb.mseen merge from storage ra:transport rb.mnew")
			raw("function ${meetPend.asId()}")
			raw("scoreboard players set #conflict $T 1")
		}

		// Internal: put every network rebuild/meet_settle listed (`rb.mq`) on `pending`.
		pack.define(meetPend) {
			raw("execute unless data storage ra:transport rb.mq[0] run return 0")
			raw("execute store result storage ra:transport rb.p.id int 1 run data get storage ra:transport rb.mq[0]")
			raw("function ${Scope.pend.asId()} with storage ra:transport rb.p")
			raw("data remove storage ra:transport rb.mq[0]")
			raw("function ${meetPend.asId()}")
		}
	}
}
