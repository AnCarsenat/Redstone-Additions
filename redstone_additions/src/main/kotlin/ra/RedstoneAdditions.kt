package ra

import ra.modules.signal.SignalModule

import io.github.ayfri.kore.pack.packFormat
import io.github.ayfri.kore.DataPack
import io.github.ayfri.kore.arguments.chatcomponents.textComponent
import io.github.ayfri.kore.arguments.colors.Color
import io.github.ayfri.kore.configuration
import io.github.ayfri.kore.dataPack
import io.github.ayfri.kore.iconPath
import io.github.ayfri.kore.path
import io.github.ayfri.kore.pack.pack
import io.github.ayfri.kore.validation.Severity
import io.github.ayfri.kore.validation.checks.CommandSyntaxCheck
import io.github.ayfri.kore.validation.checks.TargetVersionCheck
import io.github.ayfri.kore.validation.checks.UndeclaredSymbolCheck
import io.github.ayfri.kore.validation.checks.UndefinedReferenceCheck
import io.github.ayfri.kore.validation.checks.UnknownCommandCheck
import io.github.ayfri.kore.validation.checks.UnknownVanillaIdCheck
import io.github.ayfri.kore.validation.validation
import ra.advancements.AdvancementsPart
import ra.core.GameplayModule
import ra.core.PackPart
import ra.core.PackValidator
import ra.core.Ra
import ra.example.ExamplePart
import ra.hub.HubPart
import ra.hub.uninstall.uninstallGaps
import ra.settings.purge.Purge
import ra.lib.RaLibPart
import ra.migrations.MigrationsPart
import ra.modules.audio.AudioModule
import ra.modules.automation.AutomationModule
import ra.modules.chunkloader.ChunkLoaderModule
import ra.modules.displays.DisplaysModule
import ra.modules.enchanting.EnchantingModule
import ra.modules.ender.EnderModule
import ra.modules.farming.FarmingModule
import ra.modules.gates.GatesModule
import ra.modules.infinite.InfiniteModule
import ra.modules.interactive.InteractiveModule
import ra.modules.jetpacks.JetpacksModule
import ra.modules.multiblock.MultiblockModule
import ra.modules.railworks.RailworksModule
import ra.modules.security.SecurityModule
import ra.modules.sensors.SensorsModule
import ra.modules.storage.StorageModule
import ra.modules.wireless.WirelessModule
import ra.modules.wires.WiresModule
import ra.multiblocklib.MultiblockLibPart
import ra.settings.SettingsPart
import ra.tools.ToolsPart

/** The whole pack: which parts it is made of, in which order, and its metadata. */
object RedstoneAdditions {
	/**
	 * The pack version, e.g. `6.0.0`. Single source of truth: `version` in
	 * `redstone_additions/gradle.properties`, passed in by the Kore Gradle plugin as the
	 * `ra.version` system property. A run without the plugin (the IDE's `MainKt`) reads the same
	 * file from the working directory, so the version is never written down twice.
	 */
	val VERSION: String = System.getProperty("ra.version")
		?: java.io.File("gradle.properties").takeIf { it.isFile }?.readLines()
			?.firstNotNullOfOrNull { Regex("""^\s*version\s*=\s*(\S+)""").find(it)?.groupValues?.get(1) }
		?: "dev"
	const val PACK_NAME = "redstone_additions"

	/**
	 * Modules kept in the source but left out of the pack unless the build is run with
	 * `-Pra.unreleased` ([SignalModule]). The default build, DevWorld deploys included, and the
	 * Modrinth release leave them out.
	 */
	val UNRELEASED: Boolean get() = System.getProperty("ra.unreleased", "false").toBoolean()

	/**
	 * Gameplay modules. `ra:load` and `ra:tick` call them in this order, which is the order the
	 * beet version hard-coded in `ra:load` / `ra:tick`.
	 */
	val modules: List<GameplayModule> = listOf(
		InteractiveModule,
		StorageModule,
		SensorsModule,
		GatesModule,
		WirelessModule,
		WiresModule,
		ChunkLoaderModule,
		MultiblockModule,
		EnchantingModule,
		InfiniteModule,
		JetpacksModule,
		EnderModule,
		DisplaysModule,
		AutomationModule,
		SecurityModule,
		FarmingModule,
		RailworksModule,
		AudioModule,
	) + listOfNotNull(SignalModule.takeIf { UNRELEASED })

	/**
	 * Every part, in registration order. Parts that build shared dispatch functions from the
	 * registry ([ToolsPart]: goggles and wrench; [HubPart]: load, tick, bundles) come last so
	 * that everything has registered by the time they read it.
	 */
	val parts: List<PackPart> = listOf(RaLibPart, MultiblockLibPart, SettingsPart, MigrationsPart) +
		modules +
		listOf(ExamplePart, AdvancementsPart, ToolsPart, HubPart)

	/**
	 * Strict mode fails generation on a reference to something the pack never defines (Kore's
	 * `undefined-reference`). Turned off with `-Pra.strict=false` while only part of the pack is
	 * ported; those problems are then printed as warnings. Every other check fails either way.
	 */
	private val strict get() = System.getProperty("ra.strict", "true").toBoolean()

	fun build(output: String): DataPack = dataPack(PACK_NAME) {
		path(output)
		iconPath("pack.png")

		configuration {
			prettyPrint = true
			prettyPrintIndent = "  "

			// Kore checks the pack as it is written: command syntax against the 26.3 command
			// tree, `$` lines without a `$(variable)`, references to functions, tags, predicates...
			// the pack never defines, objectives used but never created, and unknown command
			// words or vanilla ids. Every rule fails the build. [PackValidator] adds the checks
			// Kore does not make.
			validation {
				this[UndefinedReferenceCheck] = if (strict) Severity.ERROR else Severity.WARNING
				this[UndeclaredSymbolCheck] = Severity.ERROR
				this[UnknownCommandCheck] = Severity.ERROR
				this[UnknownVanillaIdCheck] = Severity.ERROR
				// Kore targets 26.3 (format 121); the pack declares 26.4 (129) on purpose, see `pack { }`.
				this[TargetVersionCheck] = Severity.OFF
				// Skipped by Kore for a pack that leaves 26.3 out; Main.kt runs it on the written pack.
				this[CommandSyntaxCheck] = Severity.OFF
			}
		}

		pack {
			// The pack supports the latest release only: 26.4 and 26.4.1 (format 129). Kore still
			// targets 26.3 (format 121), so the formats are set here rather than left at its
			// default, and Kore's command check runs against the 26.3 tree.
			minFormat = packFormat(129)
			maxFormat = packFormat(129)
			description = textComponent("⚡ ", Color.RED) { bold = true } +
				textComponent("Redstone Additions", Color.GOLD) { bold = true } +
				textComponent(" v$VERSION\n", Color.YELLOW) +
				textComponent("Automate ", Color.GRAY) { italic = true } +
				textComponent("Everything", Color.WHITE) { italic = true; bold = true } +
				textComponent(" • ", Color.DARK_GRAY) +
				textComponent("by ", Color.GRAY) +
				textComponent("Ancar", Color.AQUA) { underlined = true }
		}

		if (UNRELEASED) SignalModule.hookIntoWires()
		val ra = Ra(this)
		for (part in parts) with(part) { ra.register() }
		ra.runDeferred()

		// Whatever the pack creates, the uninstall removes. Not behind `strict`: a world left with
		// objectives or storage after an uninstall is a bug however the pack was built.
		uninstallGaps(this).let { gaps ->
			check(gaps.isEmpty()) { "The uninstall leaves these behind:\n" + gaps.joinToString("\n") { "  - $it" } }
		}

		Purge.unstampedMarkers(this).let { bad ->
			check(bad.isEmpty()) { "Persistent RA markers summoned without the purge stamp (the unloaded-area clean-up would kill them):\n" + bad.joinToString("\n") { "  - $it" } }
		}

		// The checks Kore's validation (configuration above) does not make.
		PackValidator.itemSummonsWithoutItem(this).let { bad ->
			check(bad.isEmpty()) { "Item entities summoned empty (discarded at once, and whatever fills them in hits another item):\n" + bad.joinToString("\n") { "  - $it" } }
		}
		PackValidator.preTwentySixThreeSyntax(this).let { bad ->
			check(bad.isEmpty()) { "Lines Minecraft 26.3 cannot parse (each one drops its whole function):\n" + bad.joinToString("\n") { "  - $it" } }
		}
		PackValidator.ungatedLoadMessages(this).let { bad ->
			check(bad.isEmpty()) { "Load-time chat lines that ignore \"Show the load message\" (use loadMessage, or loadNotice for a warning):\n" + bad.joinToString("\n") { "  - $it" } }
		}
		PackValidator.undefinedProviders(this).let { bad ->
			check(bad.isEmpty()) { "Named providers with no file (every function naming one fails to load):\n" + bad.joinToString("\n") { "  - $it" } }
		}
	}
}
