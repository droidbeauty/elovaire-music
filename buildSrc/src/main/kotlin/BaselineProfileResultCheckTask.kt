import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

internal fun verifyBaselineProfileResults(results: Collection<File>, profiles: Collection<File>, runStartedAt: Long = 0L) {
    val freshResults = results.filter { it.lastModified() >= runStartedAt }
    val freshProfiles = profiles.filter { it.lastModified() >= runStartedAt }
    check(freshResults.isNotEmpty()) { "Baseline Profile generation produced no fresh instrumentation result." }
    val passed = mutableSetOf<String>()
    freshResults.forEach { result ->
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }
        val cases = factory.newDocumentBuilder().parse(result).getElementsByTagName("testcase")
        for (index in 0 until cases.length) {
            val test = cases.item(index) as org.w3c.dom.Element
            if (test.getAttribute("classname") != BASELINE_PROFILE_TEST_CLASS) continue
            val name = test.getAttribute("name")
            if (name !in setOf("generateStartupProfile", "generateBaselineProfile")) continue
            check(test.getElementsByTagName("skipped").length == 0 &&
                test.getElementsByTagName("failure").length == 0 &&
                test.getElementsByTagName("error").length == 0) {
                "Baseline Profile test $name did not pass."
            }
            passed += name
        }
    }
    check(passed.containsAll(setOf("generateStartupProfile", "generateBaselineProfile"))) {
        "Baseline Profile generation must run both startup and baseline tests."
    }
    listOf("-startup-prof.txt", "-baseline-prof.txt").forEach { suffix ->
        val matching = freshProfiles.filter { it.name.endsWith(suffix) }
        check(matching.isNotEmpty()) { "Baseline Profile generation produced no fresh $suffix artifact." }
        matching.forEach { profile ->
            val hasApplicationMethod = profile.useLines { lines ->
                lines.any {
                    it.dropWhile { flag -> flag in "HSP" }.startsWith("Lelovaire/music/droidbeauty/app/") && "->" in it
                }
            }
            check(hasApplicationMethod) { "Generated profile ${profile.name} lacks Elovaire method rules." }
        }
    }
}

abstract class BaselineProfileResultCheckTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val testResultFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val generatedProfileFiles: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val runMarkerFile: RegularFileProperty

    @TaskAction
    fun verify() {
        verifyBaselineProfileResults(
            testResultFiles.files.filter { it.isFile },
            generatedProfileFiles.files.filter { it.isFile },
            runMarkerFile.get().asFile.lastModified(),
        )
    }
}
