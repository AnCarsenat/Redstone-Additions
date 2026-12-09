package ra.lib.transport.rebuild

import ra.core.Obj
import ra.core.Ra
import ra.core.define
import ra.core.raw
import ra.lib.lib
import ra.lib.transport.TrTag
import ra.lib.transport.rebuild.Absorb.registerAbsorb
import ra.lib.transport.rebuild.Clamp.registerClamp
import ra.lib.transport.rebuild.Flood.registerFlood
import ra.lib.transport.rebuild.Job.registerJob
import ra.lib.transport.rebuild.NetCap.registerNetCap
import ra.lib.transport.rebuild.Scope.registerScope
import ra.lib.transport.rebuild.Snapshot.registerSnapshot

/**
 * `ra_lib:transport/rebuild/run`: start bringing the networks up to date with the nodes that
 * joined or left. Called by transport/tick when the topology changed and no rebuild job is running.
 *
 * Only the networks the change touched are recounted (rebuild/scope says which). Those are taken
 * apart and put back together: each keeps one node tagged ra.tr.root, the network's contents are
 * parked on that node at the commit, then summed back into whichever network the node lands in.
 * Every other network is left exactly as it is, and can only GROW in a rebuild, by adopting new
 * nodes that touch it.
 *
 * A REBUILD IS A JOB OVER SEVERAL TICKS (#42, option E). This function only chooses the scope and
 * marks the nodes taking part; rebuild/job_tick does the work, a budget of nodes per tick, in the
 * shadow (`ra.tr.next`), and commits it in one tick. See [Job].
 *
 * WHY NOT EVERYTHING, EVERY TIME
 * That is what this used to do, and `@e` only sees loaded entities: a network whose root was in an
 * unloaded chunk had its record wiped with nobody carrying its contents, and a network half in
 * view was recounted from that half and clamped to its capacity. Laying one pipe anywhere emptied
 * every tank out of view. A network is now only taken apart when every node of it is in view, and
 * its id and record are untouched otherwise.
 *
 * THE INVARIANT: a network's `amount` is exactly the sum of its `amounts`. A rebuild carries the
 * per-medium breakdown and nothing else, and the commit sums the total back from what was carried
 * -- see snapshot_read. The order of the commit's passes is load-bearing; each comment says why.
 */
object Rebuild {
	val run = lib("transport/rebuild/run")

	private const val T = Obj.TR_TMP

	fun Ra.registerRebuild() {
		pack.define(run) {
			raw("data remove storage ra:transport rb")

			// Tags and `ra.tr.next` left on a marker by a job that was stopped, or by one that was
			// running when the world was saved, would be read as this job's: a stale claimed node
			// counted twice, a stale fresh root clamping a kept network. None of them means anything
			// between jobs, so they all go first. (A marker out of view keeps them; one that loads
			// while a job runs is caught by job_tick's count.)
			for (tag in Job.JOB_TAGS) raw("tag @e[type=marker,tag=$tag] remove $tag")
			raw("scoreboard players reset @e[type=marker] ${Obj.TR_NEXT}")

			raw("execute store result score #now $T run time query gametime")
			raw("data modify storage ra:transport job set value {phase:\"edge\",named:[],full:[]}")
			raw("execute store result storage ra:transport job.started int 1 run scoreboard players get #now $T")
			raw("execute if score #rb_again $T matches 1 run data modify storage ra:transport job.again set value 1b")
			for (name in listOf("#meet", "#conflict", "#next_net", "#cap_m", "#job_done", "#job_mark")) raw("scoreboard players set $name $T 0")
			raw("scoreboard players operation #job_last $T = #now $T")

			// The server's maximum network size, for rebuild/net_cap. Once per job.
			raw("function ${NetCap.read.asId()}")

			// --- Which networks may be taken apart ---
			raw("function ${Scope.scope.asId()}")

			// A fresh number must never be one about to be inherited (rebuild/seed). nextId already
			// skips every id that has a record; this covers a network in scope whose record is gone.
			raw("scoreboard players operation #net_seq $T > @e[type=marker,tag=${TrTag.SCOPE},tag=${TrTag.ROOT}] ${Obj.TR_NET}")

			// --- The nodes taking part: the networks in scope, and every node with no network ---
			// A node placed from now on is not one of them: it stays on network 0 until the next job.
			raw("tag @e[type=marker,tag=${TrTag.NODE},scores={${Obj.TR_NET}=0}] add ${TrTag.JOB}")
			raw("tag @e[type=marker,tag=${TrTag.SCOPE}] add ${TrTag.JOB}")
			raw("scoreboard players set @e[type=marker,tag=${TrTag.JOB}] ${Obj.TR_NEXT} 0")
			raw("execute store result score #job_n $T if entity @e[type=marker,tag=${TrTag.JOB}]")

			// A small job is done in this same tick, as a rebuild always was.
			raw("function ${Job.tick.asId()}")
		}

		registerJob()
		registerScope()
		registerFlood()
		registerNetCap()
		registerSnapshot()
		registerAbsorb()
		registerClamp()
	}
}
