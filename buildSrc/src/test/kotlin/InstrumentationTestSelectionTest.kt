import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstrumentationTestSelectionTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun everyDeviceMustReportEveryRequestedClassOrMethod() {
        val first = temporaryFolder.newFile("TEST-first.xml")
        val second = temporaryFolder.newFile("TEST-second.xml")
        val a = """<testcase classname="a.First" name="check"/>"""
        val b = """<testcase classname="b.Second" name="run"/>"""
        val selection = "a.First,b.Second#run"
        first.writeText("""<testsuites tests="2"><testsuite>$a$b</testsuite></testsuites>""")
        second.writeText("<testsuite>$a</testsuite>")
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(first, second), 0L, selection)
        }
        second.writeText("<testsuite>$a$b</testsuite>")
        requireFreshInstrumentationResults(listOf(first, second), 0L, selection)
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(first), 0L, "b.Second#other")
        }
    }

    @Test
    fun incompleteReportCannotPassOnTheStrengthOfOneCompletedCase() {
        val result = temporaryFolder.newFile("TEST-device.xml")
        result.writeText("""<testsuites tests="2"><testsuite><testcase name="first"/></testsuite></testsuites>""")
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(result), 0L)
        }
    }

    @Test
    fun instrumentationRequiresFreshCompletedTests() {
        val result = temporaryFolder.newFile("TEST-device.xml")
        result.writeText("<testsuite tests=\"0\" />")
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(result), 0L)
        }
        result.writeText("<testsuite tests=\"1\"><testcase name=\"aborted\"><skipped /></testcase></testsuite>")
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(result), 0L)
        }
        result.writeText("<testsuite tests=\"1\"><testcase name=\"aborted\"><failure>org.junit.AssumptionViolatedException</failure></testcase></testsuite>")
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(result), 0L)
        }
        result.writeText("<testsuite tests=\"1\"><testcase name=\"passed\" /></testsuite>")
        assertThrows(IllegalStateException::class.java) {
            requireFreshInstrumentationResults(listOf(result), result.lastModified() + 1L)
        }
        requireFreshInstrumentationResults(listOf(result), 0L)
    }

    @Test
    fun blankSelectionDoesNotNarrowTheDefaultSuite() {
        assertNull(normalizedInstrumentationTestClass("  "))
        assertNull(normalizedInstrumentationTestClass(null))
    }

    @Test
    fun focusedSelectionIsTrimmedAndPreserved() {
        assertEquals(
            ROOM_QUERY_PLAN_TEST_CLASS,
            normalizedInstrumentationTestClass(" $ROOM_QUERY_PLAN_TEST_CLASS "),
        )
    }

    @Test
    fun profileVariantPreservesFocusedSelectionOutsideFullQualification() {
        assertEquals(
            "$BASELINE_PROFILE_TEST_CLASS#generateStartupProfile",
            profileInstrumentationTestClass(
                listOf(":macrobenchmark:connectedProfileAndroidTest"),
                " $BASELINE_PROFILE_TEST_CLASS#generateStartupProfile ",
            ),
        )
        assertEquals(BASELINE_PROFILE_TEST_CLASS, profileInstrumentationTestClass(emptyList(), null))
    }

    @Test
    fun fullQualificationGeneratesBothProfilesDespiteFocusedBenchmarkSelection() {
        listOf("generateBaselineProfile", ":performanceQuality", ":technicalQualification").forEach { task ->
            assertEquals(BASELINE_PROFILE_TEST_CLASS, profileInstrumentationTestClass(listOf(task), "some.FocusedTest"))
        }
    }
}
