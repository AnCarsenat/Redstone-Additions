package ra.lib.transport

import io.github.ayfri.kore.arguments.types.literals.allEntities
import io.github.ayfri.kore.generated.EntityTypes
import ra.core.Storage
import ra.lib.fake

/** Shared names of the transport engine. Everything it keeps lives in `storage ra:transport`. */
internal val TR = Storage.TRANSPORT

/** A scratch fake player on `ra.tr.tmp` (`#net_want`, `#next_net`...). */
internal fun tr(name: String) = fake(name)

/** Tags the engine puts on node markers. */
internal object TrTag {
	const val NODE = "ra.tr.node"
	const val ROOT = "ra.tr.root"
	const val FRONTIER = "ra.tr.frontier"
	const val WAVE = "ra.tr.wave"

	/** Rebuild only: a node of a network this rebuild is allowed to take apart and put back. */
	const val SCOPE = "ra.tr.scope"

	/** Rebuild only: a node given a network during this rebuild, whose capacity and carry still have to be added. */
	const val CLAIMED = "ra.tr.claimed"

	/** Rebuild only: the root of a network created from nothing in this rebuild, the only kind the clamp may trim. */
	const val FRESH = "ra.tr.fresh"

	/**
	 * Rebuild job only: a node the running job will give a network to (the nodes of the networks
	 * it took in, and the nodes that had none when it started). Its new network is `ra.tr.next`.
	 */
	const val JOB = "ra.tr.job"

	/** Rebuild job only: a node the current phase has already looked at (edge test, adoption). */
	const val CHECKED = "ra.tr.checked"

	/** Load only: a node whose network is already on `fullq`, while rebuild/full_collect lists them. */
	const val LISTED = "ra.tr.listed"

	/**
	 * A node kept off every network because joining would have taken a network past the server's
	 * maximum network size (rebuild/net_cap). It has no [NODE] tag, so no rebuild sees it, and the
	 * blocks that re-enrol nodes missing [NODE] (old electric nodes, powered switches, Ender Fluid
	 * Vaults) skip it, until the block is placed again or net/leave or net/rejoin runs on it
	 * (a switch turned off and on again).
	 */
	const val REFUSED = "ra.tr.refused"

	/**
	 * A node that joined (net/join, net/rejoin) and has not been in a network since. Only such a
	 * node can be refused for the maximum network size: a node that was already part of a network
	 * (one a rebuild took apart, even one cut short) never is. Removed once the node has a network.
	 */
	const val NEW = "ra.tr.new"
}

/** `@e[type=marker,tag=<tag>]`, optionally narrowed further. */
internal fun trMarkers(tag: String, extra: io.github.ayfri.kore.arguments.selector.SelectorArguments.() -> Unit = {}) =
	allEntities {
		type = EntityTypes.MARKER
		this.tag = tag
		extra()
	}
