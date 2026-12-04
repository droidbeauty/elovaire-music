import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.GradleException
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseVisibilityQueriesTest {
    private fun manifest(queries: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(ByteArrayInputStream(
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android">$queries</manifest>""".toByteArray(),
    ))

    @Test fun permitsReviewedToolAndMediaControllerQuery() {
        validateReleaseVisibilityQueries(manifest("""
            <queries>
                <package android:name="com.chelpus.lackypatch"/>
                <intent><action android:name="android.service.notification.NotificationListenerService"/></intent>
            </queries>
        """.trimIndent()))
    }

    @Test fun rejectsAdditionalPackageIntentProviderAndIntentData() {
        val additions = listOf(
            """<package android:name="unreviewed.example"/>""",
            """<intent><action android:name="android.intent.action.VIEW"/></intent>""",
            """<provider android:authorities="unreviewed.example"/>""",
            """<intent><action android:name="android.service.notification.NotificationListenerService"/><data android:mimeType="*/*"/></intent>""",
        )
        additions.forEach { extra ->
            val document = manifest("""<queries><package android:name="com.chelpus.lackypatch"/>$extra</queries>""")
            assertThrows(GradleException::class.java) { validateReleaseVisibilityQueries(document) }
        }
    }

    @Test fun rejectsAlternativePermissionDeclarations() {
        val document = manifest("""<uses-permission-sdk-23 android:name="android.permission.QUERY_ALL_PACKAGES"/>""")
        assertThrows(GradleException::class.java) { validateReleasePermissionDeclarationForms(document) }
        validateReleasePermissionDeclarationForms(manifest("""<uses-permission android:name="android.permission.INTERNET"/>"""))
    }

    @Test fun multicastPermissionIsPresentOnceAndCappedAtApi33() {
        val name = "android.permission.CHANGE_WIFI_MULTICAST_STATE"
        val approved = """<uses-permission android:name="$name" android:maxSdkVersion="33"/>"""
        validateReleaseMulticastPermission(manifest(approved))
        listOf("", """<uses-permission android:name="$name"/>""", approved + approved,
            """<uses-permission android:name="$name" android:maxSdkVersion="34"/>""").forEach { declaration ->
            assertThrows(GradleException::class.java) { validateReleaseMulticastPermission(manifest(declaration)) }
        }
    }

    @Test fun rejectsMissingOrDuplicateReviewedPackage() {
        listOf("<queries/>", """<queries><package android:name="com.chelpus.lackypatch"/><package android:name="com.chelpus.lackypatch"/></queries>""").forEach { queries ->
            assertThrows(GradleException::class.java) { validateReleaseVisibilityQueries(manifest(queries)) }
        }
    }
}
