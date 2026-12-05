package ra.settings.pages

import ra.core.Ns
import ra.lib.transport.rebuild.NetCap

/**
 * Networks, a subcategory of [WiresPage] (Power & Fluids): settings of the transport engine itself,
 * which every pipe, wire and Item Pipe network shares. Its own page, appended to
 * [SettingsPages.all], so no existing page's buttons are renumbered.
 */
val NetworksPage = Page(
	"networks", "Networks", Ns.WIRES,
	listOf(
		IntRow(NetCap.KEY, "Max network size (blocks)", Scope.GLOBAL, default = NetCap.DEFAULT, min = NetCap.MIN, max = NetCap.MAX, step = 100),
		NoteRow("Pipes, wires and Item Pipes. A block that would take a network past this is left unconnected."),
		NoteRow("Networks already bigger keep working; they just cannot grow."),
	),
	parent = "wires",
)
