import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BaselineProfileResultCheckTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun result(cases: String) = temporaryFolder.newFile().apply {
        writeText("<testsuites><testsuite>$cases</testsuite></testsuites>")
    }

    private fun testCase(name: String, body: String = "") =
        "<testcase classname=\"$BASELINE_PROFILE_TEST_CLASS\" name=\"$name\">$body</testcase>"

    private fun profile(suffix: String, appRule: String = "HSPLelovaire/music/droidbeauty/app/MainActivity;->onCreate()V") =
        temporaryFolder.newFile("result$suffix").apply {
            writeText((List(101) { "Landroidx/Foo;" } + appRule).joinToString("\n"))
        }

    @Test fun acceptsBothPassedTestsAndSourceMethodProfiles() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        verifyBaselineProfileResults(listOf(results), listOf(profile("-startup-prof.txt"), profile("-baseline-prof.txt")))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsFocusedRunMissingBaselineTest() {
        verifyBaselineProfileResults(listOf(result(testCase("generateStartupProfile"))), emptyList())
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsFailedBaselineTest() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile", "<failure/>"))
        verifyBaselineProfileResults(listOf(results), emptyList())
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsMissingBaselineArtifact() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        verifyBaselineProfileResults(listOf(results), listOf(profile("-startup-prof.txt")))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsProfilesWithoutAppMethodRules() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        verifyBaselineProfileResults(listOf(results), listOf(profile("-startup-prof.txt", "Lelovaire/music/droidbeauty/app/MainActivity;"), profile("-baseline-prof.txt")))
    }
    @Test fun acceptsResultsAndProfilesWrittenAfterRunMarker() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        val startup = profile("-startup-prof.txt")
        val baseline = profile("-baseline-prof.txt")
        listOf(results, startup, baseline).forEach { check(it.setLastModified(3_000L)) }
        verifyBaselineProfileResults(listOf(results), listOf(startup, baseline), 2_000L)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsResultsFromAnEarlierRun() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        check(results.setLastModified(1_000L))
        verifyBaselineProfileResults(listOf(results), emptyList(), 2_000L)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsProfilesFromAnEarlierRun() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        val startup = profile("-startup-prof.txt")
        val baseline = profile("-baseline-prof.txt")
        check(results.setLastModified(3_000L))
        check(startup.setLastModified(3_000L))
        check(baseline.setLastModified(1_000L))
        verifyBaselineProfileResults(listOf(results), listOf(startup, baseline), 2_000L)
    }

    @Test fun acceptsSmallProfilesWithValidApplicationMethods() {
        val results = result(testCase("generateStartupProfile") + testCase("generateBaselineProfile"))
        val startup = temporaryFolder.newFile("small-startup-prof.txt").apply {
            writeText("HSPLelovaire/music/droidbeauty/app/MainActivity;->onCreate()V\n")
        }
        val baseline = temporaryFolder.newFile("small-baseline-prof.txt").apply {
            writeText("Lelovaire/music/droidbeauty/app/MainActivity;->onCreate()V\n")
        }
        verifyBaselineProfileResults(listOf(results), listOf(startup, baseline))
    }

}
