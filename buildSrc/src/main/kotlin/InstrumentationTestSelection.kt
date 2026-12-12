import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

const val ANDROID_TEST_CLASS_PROPERTY = "app.androidTestClass"
const val ROOM_QUERY_PLAN_TEST_CLASS =
    "elovaire.music.droidbeauty.app.data.library.db.RoomQueryPlanQualificationTest"
const val BASELINE_PROFILE_TEST_CLASS =
    "elovaire.music.droidbeauty.app.macrobenchmark.BaselineProfileGenerator"

fun normalizedInstrumentationTestClass(value: String?): String? {
    return value?.trim()?.takeIf(String::isNotBlank)
}

fun requireFreshInstrumentationResults(results: Collection<File>, startedAt: Long, selection: String? = null) {
    val fresh = results.filter { it.isFile && it.lastModified() >= startedAt }
    check(fresh.isNotEmpty()) { "Instrumentation produced no fresh test results." }
    fresh.forEach { result ->
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }
        val root = factory.newDocumentBuilder().parse(result).documentElement
        val cases = root.getElementsByTagName("testcase")
        if (root.hasAttribute("tests")) {
            check(root.getAttribute("tests").toInt() == cases.length) {
                "Instrumentation result ${result.name} has an incomplete test count."
            }
        }
        val missing = selection?.split(',')?.map(String::trim)?.toMutableSet() ?: mutableSetOf()
        val completed = (0 until cases.length).count { index ->
            val test = cases.item(index) as Element
            val className = test.getAttribute("classname")
            missing.remove(className)
            missing.remove("$className#${test.getAttribute("name")}")
            test.getElementsByTagName("skipped").length == 0 &&
                test.getElementsByTagName("failure").length == 0 &&
                test.getElementsByTagName("error").length == 0
        }
        check(missing.isEmpty()) { "Instrumentation result ${result.name} omitted requested tests: $missing" }
        check(completed > 0) { "Instrumentation result ${result.name} contains no completed passing tests." }
    }
}

fun profileInstrumentationTestClass(requestedTasks: List<String>, selectedClass: String?): String {
    val selected = normalizedInstrumentationTestClass(selectedClass)
    val fullProfileRequested = requestedTasks.any { taskName ->
        taskName.endsWith("generateBaselineProfile") ||
            taskName.endsWith("performanceQuality") ||
            taskName.endsWith("technicalQualification")
    }
    return if (selected == null || fullProfileRequested) BASELINE_PROFILE_TEST_CLASS else selected
}
