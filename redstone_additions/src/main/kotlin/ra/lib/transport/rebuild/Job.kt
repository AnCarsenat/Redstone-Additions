package ra.lib.transport.rebuild

import ra.core.Obj
import ra.core.RA_CHAT_PREFIX
import ra.core.Ra
import ra.core.define
import ra.core.raw
import ra.lib.lib
import ra.lib.transport.TrTag

/**
 * A network rebuild spread over as many ticks as it needs (#42, option E).
 *
 * A network used to be rebuilt whole in one tick or not at all, and at ~40 commands a node one of
 * more than ~1,600 nodes ran past the 65,536 commands a tick may run, was cut, and was tried again
 * for ever. A rebuild is now a job, `storage ra:transport job`, started by rebuild/run and moved on
 * by [tick] once a tick (transport/tick calls it instead of starting a new rebuild):
 *
 * 1. **edge**: every node in scope is tested for the edge of the loaded area (rebuild/edge), a
 *    batch a tick; a network that reaches out of view is taken back out of the job (rebuild/hold_id).
 * 2. **adopt**: every job node touching a kept network joins it (rebuild/adopt), a batch a tick.
 * 3. **kept**: the adoption flood out of those nodes (rebuild/spread_kept, meetings and the maximum
 *    network size), as far as the budget goes each tick.
 * 4. **fresh**: one fresh network per remaining component (rebuild/assign_next), likewise.
 * 5. **commit**: one tick (rebuild/job_commit): the records of the networks taken apart are parked
 *    on their roots and dropped, `ra.tr.next` becomes `ra.tr.net`, the new records are summed, the
 *    contents folded back in, the new networks clamped, refusals applied.
 *
 * IN THE SHADOW. Phases 1-4 only write `ra.tr.next` and tags. Every machine keeps reading
 * `ra.tr.net` and the old records, which stay valid until the commit, so a network being rebuilt
 * keeps working for the length of the job. Nothing is parked or deleted before the commit.
 *
 * WHILE A JOB RUNS
 * - A node placed is not part of it: it stays on network 0, and transport/tick starts the next job
 *   once this one is done (mark_dirty only queues).
 * - A job node broken (net/leave, rebuild/job_leave) leaves the job: the count below drops by one,
 *   and the network it was given in the shadow is named in `dirtyq`, so the next job checks
 *   whether the break split it.
 * - Every job node must still be loaded, and nothing else may carry the job tag: [tick] counts them
 *   first thing every tick, and on any difference stops the job (rebuild/job_lost) and asks for a
 *   new one. A chunk unloading under the job, or a marker coming back into view with the tags of
 *   an older job, is caught that way. It also stands in for testing the edge again at the commit:
 *   the edge phase proved every network taken in wholly loaded, and a node can only go out of view
 *   by changing the count. (The edge test itself costs ~7 commands a node, past what one tick may
 *   run for a network of 10,000.) As before 6.0.4, only the networks taken in are edge-tested:
 *   nodes that had no network carry nothing, and a new network built from them at the edge of the
 *   loaded area only meets what lies beyond once that loads and a later rebuild sees it.
 *   Not caught: a job node unloading in the very tick a marker with an older job's tags loads
 *   (equal counts). Stale tags only exist on markers that were out of view when a job ended, so
 *   this needs two unrelated chunk events in one tick; the worst outcome is an old record left
 *   beside the new ones, with its contents parked on an unloaded root, nothing deleted.
 * - **Watchdog** (#42, option A): a job that makes no progress (nodes tested, adopted or flooded,
 *   or a phase finished) for [WATCHDOG_TICKS] is stopped (rebuild/job_stall), its networks go back
 *   on `pending`, and admins are told once per load. It would take a tick cut short every time by
 *   the command limit, which the budget is there to prevent.
 * - A world saved mid-job: transport/init drops `job`, and rebuild/run clears what it left on the
 *   markers. Nothing was changed for good before the commit, and the load rebuilds anyway.
 *
 * Stopping a job (rebuild/job_abort) puts the networks it was asked for back on `pending` (and
 * the ones from the load's list back on `fullq`), so nothing it was asked to do is forgotten.
 */
object Job {
	val tick = lib("transport/rebuild/job_tick")
	val edge = lib("transport/rebuild/job_edge")
	val edgeBatch = lib("transport/rebuild/job_edge_batch")
	val adopt = lib("transport/rebuild/job_adopt")
	val adoptBatch = lib("transport/rebuild/job_adopt_batch")
	val kept = lib("transport/rebuild/job_kept")
	val commitMaybe = lib("transport/rebuild/job_commit_maybe")
	val commit = lib("transport/rebuild/job_commit")
	val commitFresh = lib("transport/rebuild/job_commit_fresh")
	val commitKept = lib("transport/rebuild/job_commit_kept")
	val again = lib("transport/rebuild/job_again")
	val abort = lib("transport/rebuild/job_abort")
	val lost = lib("transport/rebuild/job_lost")
	val stall = lib("transport/rebuild/job_stall")
	val leave = lib("transport/rebuild/job_leave")
	val leaveName = lib("transport/rebuild/job_leave_name")
	val freshPick = lib("transport/rebuild/job_fresh_pick")
	private val nameDirty = lib("transport/rebuild/job_name_dirty")

	/**
	 * Budget units per tick: the lag knob. Lower it if a rebuild tick is felt in game.
	 */
	const val TICK_BUDGET = 2048

	/**
	 * Budget units a flooded or adopted node costs. Both find their six face neighbours with one
	 * selector (#42, D2); a node tested for the edge costs one unit (~8 commands, no selector).
	 * Before D2 a node ran six selectors and cost 4. In the emulator's profile of a 1,000-node line
	 * a rebuild now takes about two thirds of the time it did (a spread node about a third), so at 3
	 * a full tick floods 682 nodes for about what 512 used to cost: rebuilds finish sooner and a
	 * rebuild tick is no heavier. At 2 the heaviest tick was about 40% dearer than before D2.
	 */
	const val FLOOD_COST = 3

	/** Nodes flooded per tick at most: 682. */
	const val TICK_BUDGET_NODES = TICK_BUDGET / FLOOD_COST

	/** Ticks without progress before a job is stopped (the watchdog, option A). */
	const val WATCHDOG_TICKS = 200

	/** Every tag that only means something while a job runs. */
	val JOB_TAGS = listOf(TrTag.SCOPE, TrTag.CLAIMED, TrTag.FRESH, TrTag.FRONTIER, TrTag.WAVE, TrTag.JOB, TrTag.CHECKED)

	private const val T = Obj.TR_TMP
	private const val NX = Obj.TR_NEXT
	private const val J = "ra:transport job"

	private fun sel(tag: String, extra: String = "") = "@e[type=marker,tag=$tag$extra]"

	fun Ra.registerJob() {
		pack.define(tick) {
			// A commit is one tick and never cut in practice (a few commands a node). If it was, the
			// job cannot be finished; stop it rather than commit twice.
			raw("execute if data storage $J{phase:\"committing\"} run return run function ${stall.asId()}")

			// A wave cut short by the command limit: its nodes go back on the frontier.
			raw("tag ${sel(TrTag.WAVE)} add ${TrTag.FRONTIER}")
			raw("tag ${sel(TrTag.WAVE)} remove ${TrTag.WAVE}")

			// Every job node still here, and no other (see the class comment).
			raw("execute store result score #job_seen $T if entity ${sel(TrTag.JOB)}")
			raw("execute unless score #job_seen $T = #job_n $T run return run function ${lost.asId()}")

			// The watchdog.
			raw("execute store result score #now $T run time query gametime")
			raw("execute if score #job_done $T > #job_mark $T run scoreboard players operation #job_last $T = #now $T")
			raw("scoreboard players operation #job_mark $T = #job_done $T")
			raw("scoreboard players operation #job_idle $T = #now $T")
			raw("scoreboard players operation #job_idle $T -= #job_last $T")
			raw("execute if score #job_idle $T matches $WATCHDOG_TICKS.. run return run function ${stall.asId()}")

			// This tick's work, phase after phase while the budget lasts.
			raw("scoreboard players set #job_cost $T $FLOOD_COST")
			raw("scoreboard players set #job_budget $T $TICK_BUDGET")
			raw("execute if data storage $J{phase:\"edge\"} run function ${edge.asId()}")
			raw("execute if score #job_budget $T matches 1.. if data storage $J{phase:\"adopt\"} run function ${adopt.asId()}")
			raw("execute if score #job_budget $T matches 1.. if data storage $J{phase:\"kept\"} run function ${kept.asId()}")
			raw("execute if score #job_budget $T matches 1.. if data storage $J{phase:\"fresh\"} run function ${Flood.assignNext.asId()}")
			raw("execute if data storage $J{phase:\"commit\"} run function ${commitMaybe.asId()}")
		}

		// Phase 1: the edge test, a batch of untested nodes in scope at a time.
		pack.define(edge) {
			raw("execute store result storage ra:transport rb.lim.n int 1 run scoreboard players get #job_budget $T")
			raw("function ${edgeBatch.asId()} with storage ra:transport rb.lim")
			raw("execute store result score #w $T if entity ${sel(TrTag.WAVE)}")
			raw("scoreboard players operation #job_budget $T -= #w $T")
			raw("scoreboard players operation #job_done $T += #w $T")
			// rebuild/edge skips a node whose network an earlier node already held.
			raw("execute as ${sel(TrTag.WAVE)} at @s run function ${Scope.edge.asId()}")
			raw("tag ${sel(TrTag.WAVE)} add ${TrTag.CHECKED}")
			raw("tag ${sel(TrTag.WAVE)} remove ${TrTag.WAVE}")
			raw("execute if entity @e[type=marker,tag=${TrTag.SCOPE},tag=!${TrTag.CHECKED},limit=1] run return 0")
			raw("tag ${sel(TrTag.CHECKED)} remove ${TrTag.CHECKED}")
			raw("data modify storage $J.phase set value \"adopt\"")
			raw("scoreboard players add #job_done $T 1")
		}

		// `job_edge_batch {n}`, internal.
		pack.define(edgeBatch) {
			raw("\$tag @e[type=marker,tag=${TrTag.SCOPE},tag=!${TrTag.CHECKED},limit=\$(n)] add ${TrTag.WAVE}")
		}

		// Phase 2: adoption, a batch of job nodes at a time. Only once every hold is known: a held
		// network is a kept one, and a node next to it joins it.
		// A node costs as much as a flooded one: both look for their six face neighbours.
		pack.define(adopt) {
			raw("scoreboard players operation #lim $T = #job_budget $T")
			raw("scoreboard players operation #lim $T /= #job_cost $T")
			raw("execute if score #lim $T matches ..0 run scoreboard players set #lim $T 1")
			raw("execute store result storage ra:transport rb.lim.n int 1 run scoreboard players get #lim $T")
			raw("function ${adoptBatch.asId()} with storage ra:transport rb.lim")
			raw("execute store result score #w $T if entity ${sel(TrTag.WAVE)}")
			raw("scoreboard players operation #job_done $T += #w $T")
			raw("scoreboard players operation #w $T *= #job_cost $T")
			raw("scoreboard players operation #job_budget $T -= #w $T")
			raw("execute as ${sel(TrTag.WAVE)} at @s run function ${Flood.adopt.asId()}")
			raw("tag ${sel(TrTag.WAVE)} add ${TrTag.CHECKED}")
			raw("tag ${sel(TrTag.WAVE)} remove ${TrTag.WAVE}")
			raw("execute if entity @e[type=marker,tag=${TrTag.JOB},tag=!${TrTag.CHECKED},scores={$NX=0},limit=1] run return 0")
			raw("tag ${sel(TrTag.CHECKED)} remove ${TrTag.CHECKED}")
			// #meet makes this flood report two kept networks meeting (rebuild/meet).
			raw("scoreboard players set #meet $T 1")
			raw("data modify storage $J.phase set value \"kept\"")
			raw("scoreboard players add #job_done $T 1")
		}

		// `job_adopt_batch {n}`, internal.
		pack.define(adoptBatch) {
			raw("\$tag @e[type=marker,tag=${TrTag.JOB},tag=!${TrTag.CHECKED},scores={$NX=0},limit=\$(n)] add ${TrTag.WAVE}")
		}

		// Phase 3: the adoption flood. Before any fresh network is seeded, so nothing touching a kept
		// network is left out of it.
		pack.define(kept) {
			raw("function ${Flood.expand.asId()}")
			raw("execute if entity @e[type=marker,tag=${TrTag.FRONTIER},limit=1] run return 0")
			raw("scoreboard players set #meet $T 0")
			raw("data modify storage $J.phase set value \"fresh\"")
			raw("scoreboard players add #job_done $T 1")
		}

		// Phase 5, when to commit: in the same tick when the job is small enough for what is left of
		// the budget (a commit costs a command or two a node), otherwise on the next tick, which
		// commits whatever the size: a commit cannot be split.
		pack.define(commitMaybe) {
			raw("execute if data storage $J{ready:1b} run return run function ${commit.asId()}")
			raw("data modify storage $J.ready set value 1b")
			raw("scoreboard players add #job_done $T 1")
			raw("execute if score #job_n $T <= #job_budget $T run function ${commit.asId()}")
		}

		// The commit: everything the old one-tick rebuild did after its flood, in the same order.
		pack.define(commit) {
			raw("data modify storage $J.phase set value \"committing\"")
			val scope = sel(TrTag.SCOPE)
			val claimed = sel(TrTag.CLAIMED)

			// --- Park the contents and drop the record of every network taken apart ---
			// Not before: until now those records were what machines read. Only the first root of
			// an id carries (rebuild/snapshot), so a network with two roots is never carried twice.
			raw("scoreboard players set $scope ${Obj.TR_CARRY} 0")
			raw("scoreboard players set $scope ${Obj.TR_OLD} 0")
			raw("data remove storage ra:transport rb.snap")
			raw("execute as ${sel(TrTag.SCOPE, ",tag=${TrTag.ROOT}")} run function ${Snapshot.snapshot.asId()}")
			raw("tag $scope remove ${TrTag.ROOT}")

			// --- The new layout ---
			raw("execute as $claimed run scoreboard players operation @s ${Obj.TR_NET} = @s $NX")

			// --- New records, then what every network got: capacity, carried total, node count ---
			// A new record after the drop above: one of the dropped networks may have had its number.
			// Before the absorb, because a network has to exist before anything can be added to it.
			raw("tag ${sel(TrTag.FRESH)} add ${TrTag.ROOT}")
			raw("execute as ${sel(TrTag.FRESH)} run function ${commitFresh.asId()}")
			raw("function ${commitKept.asId()}")

			// --- Nodes refused for the maximum network size, now that it is final ---
			raw("execute as @e[type=marker,tag=${TrTag.JOB},scores={$NX=-1}] at @s run function ${NetCap.refuseNow.asId()}")

			// --- Fold the carried per-medium breakdown back in ---
			// Before the clamp, because the clamp trims the breakdown as well as the total and there
			// is nothing to trim until this has run.
			raw("execute as ${sel(TrTag.CLAIMED, ",scores={${Obj.TR_CARRY}=1..}")} run function ${Absorb.absorb.asId()}")

			// A network can inherit more than its new capacity holds if a tank was removed. Only a
			// network built in this job is clamped: it was wholly in view, so its capacity is the
			// whole truth. A kept network may be partly out of view, and cutting it to the part that
			// is loaded is exactly the bug the scope exists to prevent.
			raw("execute as ${sel(TrTag.FRESH)} run function ${Clamp.clamp.asId()}")

			// --- Clean up: carried values are consumed, so a later rebuild cannot double-count ---
			raw("scoreboard players set $claimed ${Obj.TR_CARRY} 0")
			raw("scoreboard players set $claimed ${Obj.TR_OLD} 0")
			raw("scoreboard players reset ${sel(TrTag.JOB)} $NX")
			for (tag in JOB_TAGS) raw("tag ${sel(tag)} remove $tag")
			// A node with a network is no longer new (NetCap): it can never be refused from now on.
			raw("tag ${sel(TrTag.NEW, ",scores={${Obj.TR_NET}=1..}")} remove ${TrTag.NEW}")
			for (scratch in listOf("arg", "snapq", "snapi", "absq", "rb")) raw("data remove storage ra:transport $scratch")

			// Two kept networks met (rebuild/meet): the next job starts at once, with both of them in
			// scope from `pending`. Once only -- that job has no unassigned nodes of this one left, so
			// it cannot find the same meeting again, and job.again keeps it that way regardless.
			raw("scoreboard players set #rb_again $T 0")
			raw("execute if score #conflict $T matches 1 unless data storage $J{again:1b} run function ${again.asId()}")
			raw("data remove storage $J")
		}

		// Internal: as the seed of a new network, its record, then its sums.
		pack.define(commitFresh) {
			raw("execute store result storage ra:transport rb.cf.id int 1 run scoreboard players get @s ${Obj.TR_NET}")
			raw("function ${Flood.resetNet.asId()} with storage ra:transport rb.cf")
			raw("function ${Absorb.commitNet.asId()} with storage ra:transport rb.cf")
		}

		// Internal: the sums of every kept network that adopted nodes (rb.kept, NetCap).
		pack.define(commitKept) {
			raw("execute unless data storage ra:transport rb.kept[0] run return 0")
			raw("data modify storage ra:transport rb.kc.id set from storage ra:transport rb.kept[0]")
			raw("data remove storage ra:transport rb.kept[0]")
			raw("function ${Absorb.commitNet.asId()} with storage ra:transport rb.kc")
			raw("function ${commitKept.asId()}")
		}

		pack.define(again) {
			raw("scoreboard players set #rb_again $T 1")
			raw("scoreboard players set #rebuild_cd $T 0")
			raw("data modify storage ra:transport dirty set value 1b")
		}

		// Internal: stop the job. Nothing it did was final: drop the shadow, give back what it was
		// asked to do.
		pack.define(abort) {
			raw("scoreboard players reset ${sel(TrTag.JOB)} $NX")
			for (tag in JOB_TAGS) raw("tag ${sel(tag)} remove $tag")
			raw("data modify storage ra:transport pending append from storage $J.named[]")
			raw("data modify storage ra:transport fullq append from storage $J.full[]")
			for (scratch in listOf("rb", "job")) raw("data remove storage ra:transport $scratch")
			raw("scoreboard players set #meet $T 0")
			raw("scoreboard players set #rb_again $T 0")
		}

		// A job node went out of view (or an old job's marker came into view): start again. The new
		// job holds back whatever now reaches out of view.
		pack.define(lost) {
			raw("function ${abort.asId()}")
			raw("data modify storage ra:transport dirty set value 1b")
		}

		// The watchdog. Not asked for again at once: `pending` is retried every few seconds anyway.
		// Admins are told once per load, whatever their chat notices setting: it is a fault.
		pack.define(stall) {
			raw(
				"execute unless data storage ra:transport {stall_told:1b} run tellraw @a[tag=ra.admin] [$RA_CHAT_PREFIX," +
					"{text:\"A network rebuild (\",color:\"gold\"},{score:{name:\"#job_n\",objective:\"$T\"},color:\"gold\"}," +
					"{text:\" blocks) made no progress for 10 seconds and was stopped. Those networks keep working as they were, and it will be tried again.\",color:\"gold\"}]"
			)
			raw("data modify storage ra:transport stall_told set value 1b")
			raw("function ${abort.asId()}")
		}

		// Internal: as a job node leaving its block (net/leave) or re-enrolled (net/join, rejoin).
		pack.define(leave) {
			raw("scoreboard players remove #job_n $T 1")
			// The seed of a new network is what the commit writes its record from. Hand it on to
			// another node of that network, if it has one.
			raw("execute if entity @s[tag=${TrTag.FRESH}] run scoreboard players set #fresh_ok $T 0")
			raw("execute if entity @s[tag=${TrTag.FRESH}] run scoreboard players operation #fresh_nx $T = @s $NX")
			raw("execute if entity @s[tag=${TrTag.FRESH}] as @e[type=marker,tag=${TrTag.JOB},tag=!${TrTag.FRESH},scores={$NX=1..}] if score @s $NX = #fresh_nx $T run function ${freshPick.asId()}")
			for (tag in JOB_TAGS) raw("tag @s remove $tag")
			// The network it was given in the shadow may now be split. Name it for the next job.
			raw("execute if score @s $NX matches 1.. run function ${leaveName.asId()}")
			raw("scoreboard players reset @s $NX")
		}

		// Internal: dirtyq gets this node's shadow network, as net/leave_record_run does for its real one.
		pack.define(leaveName) {
			raw("execute store result storage ra:transport rb.ln.id int 1 run scoreboard players get @s $NX")
			raw("function ${nameDirty.asId()} with storage ra:transport rb.ln")
		}

		// Internal: first candidate wins.
		pack.define(freshPick) {
			raw("execute if score #fresh_ok $T matches 1 run return 0")
			raw("scoreboard players set #fresh_ok $T 1")
			raw("tag @s add ${TrTag.FRESH}")
		}

		// `job_name_dirty {id}`: put network <id> on `dirtyq`, once.
		pack.define(nameDirty) {
			raw("\$execute unless data storage ra:transport dirtyset.n\$(id) run data modify storage ra:transport dirtyq append value \$(id)")
			raw("\$data modify storage ra:transport dirtyset.n\$(id) set value 1b")
		}
	}
}
