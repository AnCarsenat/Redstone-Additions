package ra

import io.github.ayfri.kore.DataPack
import io.github.ayfri.kore.generated.DEFAULT_PACK_FORMAT
import io.github.ayfri.kore.validation.Severity
import io.github.ayfri.kore.validation.Validation
import io.github.ayfri.kore.validation.checks.CommandSyntaxCheck
import io.github.ayfri.kore.validation.log
import java.io.File

/**
 * Entry point run by the Kore Gradle plugin (`gradlew koreBuild` / `koreRun`).
 *
 * The plugin passes its output directory as the `kore.output` system property; `out` is the
 * fallback when `main` is run straight from the IDE.
 */
fun main() {
	val output = System.getProperty("kore.output") ?: "out"
	// Checked before generating, so a missing file never leaves a half-written pack behind.
	val loose = LOOSE_FILES.map { File(it) }.onEach {
		check(it.isFile) { "${it.name} not found in ${File("").absolutePath}; it ships inside the pack" }
	}
	RedstoneAdditions.build(output).generate()
	val pack = File(output, RedstoneAdditions.PACK_NAME)
	checkCommandSyntax(pack)
	loose.forEach { it.copyTo(File(pack, it.name), overwrite = true) }
}

/**
 * Files that ship inside the pack folder next to `pack.mcmeta` without being pack content:
 * the self-updater (`python updater.py` run from inside the pack updates it from Modrinth; it
 * finds its pack by sitting in it) and the changelog. The beet build copied them with
 * `keep_loose_files.py`; Kore only writes what it generates, so they are copied here. Paths are
 * relative to the project directory, which is the working directory under the Gradle plugin.
 */
private val LOOSE_FILES = listOf("updater.py", "CHANGELOG.md")

/**
 * Kore's command-syntax check, run again on the written pack. Kore checks commands against the
 * command tree of the version it targets (26.3) and skips the check for a pack whose
 * `pack.mcmeta` leaves that version out, which ours does (it declares the latest release only;
 * see `pack { }` in [RedstoneAdditions.build]). So the pack is checked here as Kore's own
 * version would read it: the same files with `pack.mcmeta` declaring Kore's format. The 26.4
 * commands the pack uses parse the same in 26.3, so a failure here is a real one.
 */
private fun checkCommandSyntax(pack: File) {
	val format = DataPack.DEFAULT_PACK_FORMAT.major
	val files = pack.walkTopDown()
		.filter { it.isFile && it.extension in setOf("mcfunction", "json", "mcmeta") }
		.associate { it.relativeTo(pack).invariantSeparatorsPath to it.readText() }
		.toMutableMap()
	files["pack.mcmeta"] = files.getValue("pack.mcmeta")
		.replace(Regex("""("(?:min|max)_format"\s*:\s*)\d+"""), "$1$format")
	val problems = Validation.validatePack(files) {
		checks.clear()
		checks += CommandSyntaxCheck
		this[CommandSyntaxCheck] = Severity.ERROR
	}
	problems.log()
	check(problems.isEmpty()) { "${problems.size} command(s) Minecraft cannot parse, listed above" }
}
