package ra.tools.datahandler.props

import ra.core.MAX_CHOICES
import ra.core.Obj
import ra.core.Ra
import ra.core.callWith
import ra.core.define
import ra.core.executeReturnRun
import ra.core.raw
import ra.tools.datahandler.DataHandler
import ra.tools.datahandler.props.PropEditors.act
import ra.tools.datahandler.props.PropEditors.line
import ra.tools.datahandler.props.PropEditors.pling
import ra.tools.datahandler.props.PropEditors.rowActions
import ra.tools.tool

/**
 * THE CHOICE EDITOR: a choice property's row (ra.core.PropType.CHOICE), one line.
 *
 * ```
 *   filter_medium: Water  choice [Any] [Water] [Lava] [Powder Snow] [Milk] ...
 * ```
 *
 * The schema carries the options three ways: `ch` the values, `chn` their names, `chb` the
 * button texts ("[Water]"). The current one is gold, and the value is shown by its name (the raw
 * value, gray, when it is none of them; read with an nbt component, never pasted in the macro). Button r (0..MAX_CHOICES-1) writes `spec.ch[r]`, a
 * constant of the schema: nothing typed, nothing from the player in the command. The line has
 * [MAX_CHOICES] button slots; a slot with no option is an empty text and shows nothing.
 *
 * Its actions are the entry action space's (`1000 + 300 i + r`, see PropEditors), as the
 * direction editor's; the row's own action (100 + i, typed by hand) only redraws the menu.
 */
object DataHandlerChoice {
	val render = tool("data_handler/props/choice/render")
	val action = tool("data_handler/props/choice/action")
	private val row = tool("data_handler/props/choice/row")

	private const val T = Obj.TEMP
	private const val PREFIX = DataHandlerProps.PREFIX
	private const val TARGET = DataHandlerProps.TARGET

	fun Ra.registerDataHandlerChoice() {
		// {name, note, admin, admin_why, ...}: as the player, after probe, for a declared, unlocked choice.
		pack.define(render) {
			rowActions()
			executeReturnRun("unless score #dh.ri $T matches 0..${DataHandlerEntries.MAX_ROWS - 1}", PropRows.rowString, "with storage ra:dh q")
			raw("data modify storage ra:dh dq set value {cur:\"\",cc:\"gray\"}")
			for (k in listOf("name", "note", "admin", "admin_why")) raw("data modify storage ra:dh dq.$k set from storage ra:dh q.$k")
			// Not one of the options (set before, or by the Creative Data Handler): shown as it is, in gray.
			raw("\$data modify storage ra:dh dq.cur set string storage ra:dh properties.\$(name)")
			for (k in 0 until MAX_CHOICES) {
				act("dq", "a$k", k)
				raw("data modify storage ra:dh dq.b$k set value \"\"")
				raw("data modify storage ra:dh dq.b$k set from storage ra:dh spec.chb[$k]")
				raw("data modify storage ra:dh dq.c$k set value \"aqua\"")
				// The same value: copying one onto the other changes nothing (success 0).
				raw("data remove storage ra:dh cmp")
				raw("data modify storage ra:dh cmp set from storage ra:dh spec.ch[$k]")
				raw("\$execute if data storage ra:dh cmp if data storage ra:dh properties.\$(name) store success score #ch.d $T run data modify storage ra:dh cmp set from storage ra:dh properties.\$(name)")
				raw("\$execute if data storage ra:dh cmp if data storage ra:dh properties.\$(name) if score #ch.d $T matches 0 run data modify storage ra:dh dq.c$k set value \"gold\"")
				raw("\$execute if data storage ra:dh cmp if data storage ra:dh properties.\$(name) if score #ch.d $T matches 0 run data modify storage ra:dh dq.cc set value \"green\"")
				raw("\$execute if data storage ra:dh cmp if data storage ra:dh properties.\$(name) if score #ch.d $T matches 0 run data modify storage ra:dh dq.cur set from storage ra:dh spec.chn[$k]")
			}
			raw("data remove storage ra:dh cmp")
			callWith(row, "storage ra:dh dq")
			raw("data remove storage ra:dh dq")
		}
		line(
			row, """{text:"  "},{text:"$(name)",color:"white"},{text:"$(note)",color:"dark_gray",italic:true},${PropRows.ADMIN_MARK},{text:": ",color:"white"}""",
			"""{nbt:"dq.cur",storage:"ra:dh",color:"$(cc)"},{text:"  choice ",color:"aqua"}""",
			*(0 until MAX_CHOICES).flatMap { k ->
				listOf(
					"""{text:"$(b$k)",color:"$(c$k)",click_event:{action:"run_command",command:"/trigger ra.dh.action set $(a$k)"},hover_event:{action:"show_text",value:"Pick this one"}}""",
					PropEditors.SP,
				)
			}.toTypedArray(),
		)

		// {name}: as the player, from DataHandlerEntries.entryAction after probe: #dh.r the button.
		pack.define(action) {
			callWith(DataHandlerProps.refuse, "storage ra:dh q")
			raw("execute if data storage ra:dh denied run return run data remove storage ra:dh denied")
			raw("execute unless score #dh.r $T matches 0..${MAX_CHOICES - 1} run return 0")
			for (k in 0 until MAX_CHOICES) {
				val on = "if score #dh.r $T matches $k if data storage ra:dh spec.ch[$k]"
				raw("\$execute $on run data modify entity $TARGET data.properties.\$(name) set from storage ra:dh spec.ch[$k]")
				raw("""${'$'}execute $on run tellraw @s [$PREFIX,{text:"$(name)",color:"yellow"},{text:" set to ",color:"gray"},{nbt:"spec.chn[$k]",storage:"ra:dh",color:"green"}]""")
				raw("execute if score #dh.r $T matches $k unless data storage ra:dh spec.ch[$k] run return 0")
			}
			pling()
			raw("function ${DataHandler.refresh.asId()}")
		}
	}
}
