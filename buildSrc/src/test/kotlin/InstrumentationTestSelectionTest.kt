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
