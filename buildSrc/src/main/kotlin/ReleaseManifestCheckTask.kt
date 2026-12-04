import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

abstract class ReleaseManifestCheckTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val manifestFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val backupRulesFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dataExtractionRulesFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val baselineProfileFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val startupProfileFile: RegularFileProperty

    @TaskAction
    fun checkManifest() {
        val manifest = manifestFile.asFile.get()
        if (!manifest.isFile) {
            throw GradleException("Release manifest was not generated.")
        }
        val text = manifest.readText()
        listOf(
            "android:usesCleartextTraffic=\"false\"",
            "android:allowBackup=\"true\"",
            "android:dataExtractionRules=\"@xml/data_extraction_rules\"",
            "android:fullBackupContent=\"@xml/backup_rules\"",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.READ_MEDIA_AUDIO",
            "android:foregroundServiceType=\"mediaPlayback\"",
            "ElovaireMediaButtonReceiver",
            "ElovaireMediaLibraryService",
            "androidx.media3.session.MediaLibraryService",
            "android.media.browse.MediaBrowserService",
            "android.permission.INTERNET",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "androidx.core.content.FileProvider",
            "update.fileprovider",
            "@xml/update_file_paths",
        ).forEach { value ->
            if (value !in text) {
                throw GradleException("Release manifest is missing expected entry: $value")
            }
        }
        listOf(backupRulesFile, dataExtractionRulesFile).forEach { rulesFile ->
            val rules = rulesFile.asFile.get().readText()
            if ("portable_settings.xml" !in rules || "domain=\"root\"" in rules) {
                throw GradleException("Backup rules must include only portable settings.")
            }
        }
        listOf(baselineProfileFile, startupProfileFile).forEach { profileFile ->
            if (profileFile.asFile.get().readText().isBlank()) {
                throw GradleException("Release profile must not be empty: ${profileFile.asFile.get().name}")
            }
        }
        val forbiddenEntries = listOf(
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android:usesCleartextTraffic=\"true\"",
            "android:debuggable=\"true\"",
            "androidx.work.WorkManagerInitializer",
            "android.permission.MANAGE_MEDIA",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.ACCESS_MEDIA_LOCATION",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.USE_EXACT_ALARM",
            "android.permission.USE_FULL_SCREEN_INTENT",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.READ_PHONE_STATE",
            "android.permission.AD_ID",
            "android.permission.POST_NOTIFICATIONS",
            "androidx.work.impl.diagnostics.DiagnosticsReceiver",
            "androidx.profileinstaller.ProfileInstallReceiver",
            "android.intent.action.INSTALL_PACKAGE",
            "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
        )
        forbiddenEntries.forEach { value ->
            if (value in text) {
                throw GradleException("Release manifest contains forbidden entry: $value")
            }
        }
        checkStructuredManifest(manifest)
    }

    private fun checkStructuredManifest(manifest: java.io.File) {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val document = factory.newDocumentBuilder().parse(manifest)
        val androidNamespace = "http://schemas.android.com/apk/res/android"
        val manifestElement = document.documentElement
        if (manifestElement.getAttribute("package") != AppBuildConfig.Application.packageName) {
            throw GradleException("Release application ID does not match AppBuildConfig.Application.packageName.")
        }
        if (manifestElement.androidAttribute(androidNamespace, "versionCode").toIntOrNull() != AppBuildConfig.Application.versionCode) {
            throw GradleException("Release version code does not match AppBuildConfig.Application.versionCode.")
        }
        if (manifestElement.androidAttribute(androidNamespace, "versionName") != AppBuildConfig.Application.versionName) {
            throw GradleException("Release version name does not match AppBuildConfig.Application.versionName.")
        }
        val usesSdk = document.getElementsByTagName("uses-sdk").item(0) as? Element
            ?: throw GradleException("Release manifest has no uses-sdk element.")
        val minSdk = usesSdk.androidAttribute(androidNamespace, "minSdkVersion").toIntOrNull()
        if (minSdk != AppBuildConfig.Android.minSdk) {
            throw GradleException("Release min SDK must be ${AppBuildConfig.Android.minSdk}; found $minSdk.")
        }
        val targetSdk = usesSdk.androidAttribute(androidNamespace, "targetSdkVersion").toIntOrNull()
        if (targetSdk != AppBuildConfig.Android.targetSdk) {
            throw GradleException(
                "Release target SDK must be the reviewed stable API ${AppBuildConfig.Android.targetSdk}; found $targetSdk.",
            )
        }
        val application = document.getElementsByTagName("application").item(0) as? Element
            ?: throw GradleException("Release manifest has no application element.")
        if (application.androidAttribute(androidNamespace, "debuggable") == "true") {
            throw GradleException("Release application must not be debuggable.")
        }
        if (application.androidAttribute(androidNamespace, "testOnly") == "true") {
            throw GradleException("Release application must not be test-only.")
        }

        validateReleaseVisibilityQueries(document)

        validateReleasePermissionDeclarationForms(document)
        val permissionNames = document.getElementsByTagName("uses-permission")
            .asElementSequence()
            .map { it.androidAttribute(androidNamespace, "name") }
            .toSet()
        val allowedPermissions = ALLOWED_RELEASE_PERMISSIONS
        val unexpectedPermissions = permissionNames - allowedPermissions
        if (unexpectedPermissions.isNotEmpty()) {
            throw GradleException("Release manifest contains unexpected permissions: ${unexpectedPermissions.sorted()}.")
        }
        val legacyStorage = document.getElementsByTagName("uses-permission")
            .asElementSequence()
            .firstOrNull { it.androidAttribute(androidNamespace, "name") == "android.permission.READ_EXTERNAL_STORAGE" }
        if (legacyStorage?.androidAttribute(androidNamespace, "maxSdkVersion") != "32") {
            throw GradleException("READ_EXTERNAL_STORAGE must be capped at API 32.")
        }
        validateReleaseMulticastPermission(document)

        val exported = sequenceOf("activity", "service", "receiver", "provider")
            .flatMap { tag -> document.getElementsByTagName(tag).asElementSequence() }
            .filter { it.androidAttribute(androidNamespace, "exported") == "true" }
            .associateBy { it.androidAttribute(androidNamespace, "name") }
        val unexpectedExported = exported.keys - ALLOWED_EXPORTED_COMPONENTS.keys
        if (unexpectedExported.isNotEmpty()) {
            throw GradleException("Release manifest exports unexpected components: ${unexpectedExported.sorted()}.")
        }
        ALLOWED_EXPORTED_COMPONENTS.forEach { (name, requiredPermission) ->
            val component = exported[name]
                ?: throw GradleException("Required exported component is missing: $name")
            if (
                requiredPermission != null &&
                component.androidAttribute(androidNamespace, "permission") != requiredPermission
            ) {
                throw GradleException("Exported component $name must require $requiredPermission.")
            }
        }
        WIDGET_PROVIDERS.forEach { (name, resource) ->
            val receiver = exported[name] ?: throw GradleException("Widget provider is missing: $name")
            val actions = receiver.getElementsByTagName("action").asElementSequence()
                .map { it.androidAttribute(androidNamespace, "name") }.toSet()
            val metadata = receiver.getElementsByTagName("meta-data").asElementSequence()
                .firstOrNull { it.androidAttribute(androidNamespace, "name") == "android.appwidget.provider" }
            if ("android.appwidget.action.APPWIDGET_UPDATE" !in actions ||
                metadata?.androidAttribute(androidNamespace, "resource") != resource
            ) {
                throw GradleException("Widget provider has invalid launcher metadata: $name")
            }
        }
    }

    private fun Element.androidAttribute(namespace: String, name: String): String {
        return getAttributeNS(namespace, name)
    }

    private fun org.w3c.dom.NodeList.asElementSequence(): Sequence<Element> = sequence {
        for (index in 0 until length) {
            (item(index) as? Element)?.let { yield(it) }
        }
    }

    private companion object {
        val ALLOWED_RELEASE_PERMISSIONS = setOf(
            "android.permission.INTERNET",
            "android.permission.MODIFY_AUDIO_SETTINGS",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.ACCESS_LOCAL_NETWORK",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.CHANGE_WIFI_MULTICAST_STATE",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WAKE_LOCK",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "${AppBuildConfig.Application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        val ALLOWED_EXPORTED_COMPONENTS = mapOf(
            "${AppBuildConfig.Application.packageName}.MainActivity" to null,
            "${AppBuildConfig.Application.packageName}.data.playback.ElovaireMediaLibraryService" to null,
            "${AppBuildConfig.Application.packageName}.data.playback.ElovaireMediaButtonReceiver" to null,
            "${AppBuildConfig.Application.packageName}.widget.CompactWidgetReceiver" to null,
            "${AppBuildConfig.Application.packageName}.widget.ClassicWidgetReceiver" to null,
            "${AppBuildConfig.Application.packageName}.widget.CoverWidgetReceiver" to null,
            "${AppBuildConfig.Application.packageName}.widget.StudioWidgetReceiver" to null,
            "${AppBuildConfig.Application.packageName}.widget.ControlsWidgetReceiver" to null,
            "androidx.glance.appwidget.GlanceRemoteViewsService" to "android.permission.BIND_REMOTEVIEWS",
            "androidx.media3.session.BluetoothValidationActivity" to "android.permission.BLUETOOTH_PRIVILEGED",
            "androidx.work.impl.background.systemjob.SystemJobService" to "android.permission.BIND_JOB_SERVICE",
        )
        val WIDGET_PROVIDERS = mapOf(
            "${AppBuildConfig.Application.packageName}.widget.CompactWidgetReceiver" to "@xml/widget_compact_info",
            "${AppBuildConfig.Application.packageName}.widget.ClassicWidgetReceiver" to "@xml/widget_classic_info",
            "${AppBuildConfig.Application.packageName}.widget.CoverWidgetReceiver" to "@xml/widget_cover_info",
            "${AppBuildConfig.Application.packageName}.widget.StudioWidgetReceiver" to "@xml/widget_studio_info",
            "${AppBuildConfig.Application.packageName}.widget.ControlsWidgetReceiver" to "@xml/widget_controls_info",
        )
    }
}

/** Restricts all package-visibility query forms, including merged dependency declarations. */
internal fun validateReleaseVisibilityQueries(document: org.w3c.dom.Document) {
    val androidNamespace = "http://schemas.android.com/apk/res/android"
    fun children(element: Element): List<Element> = (0 until element.childNodes.length)
        .mapNotNull { element.childNodes.item(it) as? Element }

    val queries = document.getElementsByTagName("queries")
    if (queries.length != 1) throw GradleException("Release must have exactly one reviewed queries block.")
    val entries = children(queries.item(0) as Element)
    val packages = entries.filter { it.tagName == "package" }
    if (packages.size != 1 || packages.single().getAttributeNS(androidNamespace, "name") != "com.chelpus.lackypatch") {
        throw GradleException("Release package queries must match the reviewed standalone tool policy.")
    }
    val intents = entries.filter { it.tagName == "intent" }
    if (entries.any { it.tagName != "package" && it.tagName != "intent" } || intents.size > 1 ||
        intents.any { intent ->
            val parts = children(intent)
            parts.size != 1 || parts.single().tagName != "action" ||
                parts.single().getAttributeNS(androidNamespace, "name") !=
                "android.service.notification.NotificationListenerService"
        }
    ) {
        throw GradleException("Release contains an unreviewed package visibility query.")
    }
}

internal fun validateReleasePermissionDeclarationForms(document: org.w3c.dom.Document) {
    if (document.getElementsByTagName("uses-permission-sdk-23").length != 0) {
        throw GradleException("Release must declare reviewed permissions using uses-permission.")
    }
}

internal fun validateReleaseMulticastPermission(document: org.w3c.dom.Document) {
    val androidNamespace = "http://schemas.android.com/apk/res/android"
    val permissions = document.getElementsByTagName("uses-permission")
    val multicast = (0 until permissions.length).mapNotNull { permissions.item(it) as? Element }
        .filter { it.getAttributeNS(androidNamespace, "name") == "android.permission.CHANGE_WIFI_MULTICAST_STATE" }
    if (multicast.size != 1 || multicast.single().getAttributeNS(androidNamespace, "maxSdkVersion") != "33") {
        throw GradleException("CHANGE_WIFI_MULTICAST_STATE must be capped at API 33.")
    }
}
