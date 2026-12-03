import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstrumentationTestSelectionTest {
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
