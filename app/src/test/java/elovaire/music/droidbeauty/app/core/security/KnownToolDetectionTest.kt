package elovaire.music.droidbeauty.app.core.security

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class KnownToolDetectionTest {
    @Test
    fun queriesOnlyReviewedExactIdentifiers() {
        val queried = mutableListOf<String>()
        val detector = KnownToolDetection { packageName ->
            queried += packageName
            KnownToolDetection.Observation.NotVisible
        }
        assertEquals(KnownToolDetection.Result.NotObserved, detector.evaluate())
        assertEquals(listOf("com.chelpus.lackypatch"), queried)
    }

    @Test
    fun distinguishesMatchFromUnavailableVisibility() {
        assertEquals(
            KnownToolDetection.Result.Detected,
            KnownToolDetection { KnownToolDetection.Observation.Installed }.evaluate(),
        )
        assertEquals(
            KnownToolDetection.Result.Inconclusive,
            KnownToolDetection { KnownToolDetection.Observation.Unavailable }.evaluate(),
        )
    }

    @Test
    fun aConfirmedMatchTakesPrecedenceOverAnEarlierUnavailableQuery() {
        val detector = KnownToolDetection(listOf("fixture.unavailable", "fixture.detected")) { packageName ->
            if (packageName == "fixture.detected") KnownToolDetection.Observation.Installed
            else KnownToolDetection.Observation.Unavailable
        }
        assertEquals(KnownToolDetection.Result.Detected, detector.evaluate())
    }

    @Test
    fun releaseManifestDeclaresOnlyTheReviewedToolQueries() {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val document = factory.newDocumentBuilder().parse(File("src/release/AndroidManifest.xml"))
        val queries = document.getElementsByTagName("queries")
        val packages = (0 until queries.length).flatMap { index ->
            val entries = (queries.item(index) as org.w3c.dom.Element).getElementsByTagName("package")
            (0 until entries.length).map { entry ->
                (entries.item(entry) as org.w3c.dom.Element)
                    .getAttributeNS("http://schemas.android.com/apk/res/android", "name")
            }
        }
        assertEquals(KnownToolDetection.PACKAGE_NAMES.toSet(), packages.toSet())
        assertEquals(packages.size, packages.toSet().size)
    }
}
