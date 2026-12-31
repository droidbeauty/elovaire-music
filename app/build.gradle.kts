import java.io.File
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.artifacts.type.ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE
import com.android.build.api.artifact.SingleArtifact
import dev.detekt.gradle.Detekt
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.Exec

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use(::load)
    }
}

fun releaseSecret(name: String): String? = providers.gradleProperty(name).orNull
    ?: System.getenv(name)
    ?: localProperties.getProperty(name)

val instrumentationTestClass = normalizedInstrumentationTestClass(
    providers.gradleProperty(ANDROID_TEST_CLASS_PROPERTY).orNull,
)

val releaseStoreFile = releaseSecret("RELEASE_STORE_FILE")
val releaseStorePassword = releaseSecret("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSecret("RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSecret("RELEASE_KEY_PASSWORD")
val releaseSigningValues = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
)
if (releaseSigningValues.any { it != null } && releaseSigningValues.any { it.isNullOrBlank() }) {
    error("Release signing requires RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS, and RELEASE_KEY_PASSWORD.")
}
val releaseSigningConfigured = releaseSigningValues.all { !it.isNullOrBlank() }
val officialSigningCertificateSha256 = "81c10f8f0c040d623fd62aaf35a1d9f9ab509901d1e9796766168201623b669a"
val qualificationSigningCertificateSha256 = providers.gradleProperty("integrityQualificationCertSha256")
    .orElse(officialSigningCertificateSha256).get().lowercase()
val officialToolPackage = "com.chelpus.lackypatch"
val qualificationToolPackage = providers.gradleProperty("integrityQualificationToolPackage")
    .orElse(officialToolPackage).get()
require(qualificationSigningCertificateSha256.matches(Regex("[0-9a-f]{64}"))) {
    "integrityQualificationCertSha256 must be a SHA-256 certificate fingerprint without separators."
}
require(qualificationToolPackage in setOf(officialToolPackage, "elovaire.music.securityfixture.tool")) {
    "Qualification tool identity must be the reviewed tool or the isolated test fixture."
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.dependency.analysis)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = AppBuildConfig.Application.packageName
    compileSdk {
        version = release(AppBuildConfig.Android.compileSdk) {
            minorApiLevel = AppBuildConfig.Android.compileSdkMinor
        }
    }
    testBuildType = providers.gradleProperty("app.testBuildType").orElse("debug").get()

    defaultConfig {
        applicationId = AppBuildConfig.Application.packageName
        minSdk = AppBuildConfig.Android.minSdk
        targetSdk = AppBuildConfig.Android.targetSdk
        versionCode = AppBuildConfig.Application.versionCode
        versionName = AppBuildConfig.Application.versionName
        testInstrumentationRunner = AppBuildConfig.Testing.instrumentationRunner
        testProguardFiles("proguard-android-test-rules.pro")
        instrumentationTestClass?.let { testInstrumentationRunnerArguments["class"] = it }
        // Orchestrator isolates instrumentation invocations without clearing target app data.
        testInstrumentationRunnerArguments["clearPackageData"] = "false"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = rootProject.file(requireNotNull(releaseStoreFile))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        debug {
            // Use the same PNG processing as release for artwork and widget previews.
            isCrunchPngs = true
            applicationIdSuffix = ".qualification"
            buildConfigField("String", "INTEGRITY_CERT_SHA256", "\"$qualificationSigningCertificateSha256\"")
            buildConfigField("String", "INTEGRITY_TOOL_PACKAGE", "\"$qualificationToolPackage\"")
        }
        release {
            buildConfigField("String", "INTEGRITY_CERT_SHA256", "\"$officialSigningCertificateSha256\"")
            buildConfigField("String", "INTEGRITY_TOOL_PACKAGE", "\"$officialToolPackage\"")
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            buildConfigField("String", "INTEGRITY_CERT_SHA256", "\"$qualificationSigningCertificateSha256\"")
            buildConfigField("String", "INTEGRITY_TOOL_PACKAGE", "\"$qualificationToolPackage\"")
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        create("profile") {
            initWith(getByName("benchmark"))
            applicationIdSuffix = ".profile"
            buildConfigField("String", "INTEGRITY_CERT_SHA256", "\"$qualificationSigningCertificateSha256\"")
            buildConfigField("String", "INTEGRITY_TOOL_PACKAGE", "\"$qualificationToolPackage\"")
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += listOf("release")
        }
        if (testBuildType == "releaseQualification") {
            create("releaseQualification") {
                initWith(getByName("release"))
                applicationIdSuffix = ".qualification"
                buildConfigField("String", "INTEGRITY_CERT_SHA256", "\"$qualificationSigningCertificateSha256\"")
                buildConfigField("String", "INTEGRITY_TOOL_PACKAGE", "\"$qualificationToolPackage\"")
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += listOf("release")
                proguardFiles("proguard-qualification-rules.pro")
            }
        }
        if (testBuildType == "securityQualification") {
            create("securityQualification") {
                initWith(getByName("release"))
                applicationIdSuffix = ".securityqualification"
                buildConfigField("String", "INTEGRITY_CERT_SHA256", "\"$qualificationSigningCertificateSha256\"")
                buildConfigField("String", "INTEGRITY_TOOL_PACKAGE", "\"$qualificationToolPackage\"")
                signingConfig = signingConfigs.getByName("debug")
                isDebuggable = false
                matchingFallbacks += listOf("release")
                proguardFiles("proguard-qualification-rules.pro")
                proguardFiles("proguard-security-qualification-rules.pro")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(AppBuildConfig.Java.version)
        targetCompatibility = JavaVersion.toVersion(AppBuildConfig.Java.version)
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.named("profile") {
        kotlin.directories.add("src/benchmark/java")
        manifest.srcFile("src/benchmark/AndroidManifest.xml")
    }
    sourceSets.named("androidTest") {
        assets.directories.add("schemas")
    }
    if (testBuildType == "releaseQualification") {
        sourceSets.named("releaseQualification") {
            kotlin.directories.add("src/debug/java")
            manifest.srcFile("src/debug/AndroidManifest.xml")
        }
    }
    if (testBuildType == "securityQualification") {
        sourceSets.named("securityQualification") {
            kotlin.directories.add("src/debug/java")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/DebugProbesKt.bin"
            merges += "/META-INF/LICENSE.md"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        error += setOf(
            "PrivateApi",
            "BlockedPrivateApi",
            "SoonBlockedPrivateApi",
            "DiscouragedPrivateApi",
        )
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        val buildLabel = variant.buildType ?: variant.name
        val apkFileName = "${AppBuildConfig.Application.packageName}-$buildLabel.apk"
        val variantName = variant.name
        val buildDirPath = layout.buildDirectory.asFile.get().absolutePath
        val apkArtifact = variant.artifacts.get(SingleArtifact.APK)
        val variantTaskSuffix = variantName.replaceFirstChar { char ->
            if (char.isLowerCase()) char.titlecase() else char.toString()
        }

        if (variantName == "debug" || variantName == "release") {
            val installerOutput = layout.buildDirectory.file("$variantName/$apkFileName")
            tasks.matching { task -> task.name == "assemble$variantTaskSuffix" }.configureEach {
                outputs.file(installerOutput)
                doLast {
                    val installerDir = File(buildDirPath, variantName)
                    installerDir.mkdirs()
                    installerDir.listFiles()
                        ?.filter { file -> file.extension == "apk" }
                        .orEmpty()
                        .forEach(File::deleteRecursively)

                    val apkArtifactFile = apkArtifact.get().asFile
                    val sourceApk = if (apkArtifactFile.isFile) {
                        apkArtifactFile
                    } else {
                        apkArtifactFile.listFiles()
                            ?.filter { file -> file.isFile && file.extension == "apk" && !file.name.contains("androidTest") }
                            ?.singleOrNull()
                    } ?: error("$variantName APK was not generated.")
                    sourceApk.copyTo(
                        target = installerDir.resolve(apkFileName),
                        overwrite = true,
                    )
                }
            }
        }
    }
}

if (providers.gradleProperty("app.r8Diagnostics").map(String::toBoolean).getOrElse(false)) {
    android.buildTypes.named("release").configure {
        proguardFile("r8-diagnostics.pro")
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget(AppBuildConfig.Java.kotlinJvmTarget)
    }
}

// Keep the IDE's project language level at 17 while compiling and testing with this JDK.
val compilationToolchain = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(AppBuildConfig.Java.toolchainVersion))
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.UsesKotlinJavaToolchain>().configureEach {
    kotlinJavaToolchain.toolchain.use(compilationToolchain)
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.fromTarget(AppBuildConfig.Java.kotlinJvmTarget))
}
tasks.withType<JavaCompile>().configureEach {
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion.set(JavaLanguageVersion.of(AppBuildConfig.Java.toolchainVersion))
    })
}
tasks.withType<Test>().configureEach {
    javaLauncher.set(compilationToolchain)
}

ksp {
    arg("room.schemaLocation", file("schemas").path)
}

if (providers.gradleProperty("app.composeCompilerReports").map(String::toBoolean).getOrElse(false)) {
    composeCompiler {
        reportsDestination = layout.buildDirectory.dir("compose_compiler/reports")
        metricsDestination = layout.buildDirectory.dir("compose_compiler/metrics")
    }
}

detekt {
    buildUponDefaultConfig = false
    config.setFrom(rootProject.files("config/detekt/detekt.yml"))
    baseline.set(layout.projectDirectory.file("detekt-baseline.xml"))
    source.setFrom(
        files(
            "src/main/java",
            "src/test/java",
            "src/androidTest/java",
        ),
    )
}

val detektJavaLauncher = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(AppBuildConfig.Java.toolchainVersion))
}

tasks.withType<Detekt>().configureEach {
    jvmTarget.set(AppBuildConfig.Java.kotlinJvmTarget)
    jdkHome.set(detektJavaLauncher.map { launcher ->
        launcher.metadata.installationPath
    })
}

val media3Version = libs.versions.media3.get()
require(media3Version.matches(Regex("""\d+\.\d+\.\d+"""))) { "Media3 requires a stable release" }
val runtimeReleaseVersion = Regex("""\d+(?:\.\d+)+""")
val guavaAndroidVersion = libs.versions.guava.get()
require(guavaAndroidVersion.matches(Regex("""\d+\.\d+\.\d+-android""")))
configurations.configureEach {
    val shippedRuntime = name.endsWith("RuntimeClasspath") && !name.contains("Test")
    if (shippedRuntime) resolutionStrategy.failOnNonReproducibleResolution()
    resolutionStrategy.componentSelection.all {
        if (candidate.group == "androidx.media3" && candidate.version != media3Version) {
            reject("All Media3 modules must use $media3Version")
        } else if (shippedRuntime && !runtimeReleaseVersion.matches(candidate.version)) {
            // These suffixes identify Guava's Android flavor and its empty conflict-avoidance artifact.
            val approvedGuava = candidate.group == "com.google.guava" && when (candidate.module) {
                "guava" -> candidate.version == guavaAndroidVersion
                "listenablefuture" -> candidate.version == "9999.0-empty-to-avoid-conflict-with-guava"
                else -> false
            }
            if (!approvedGuava) reject("Unreviewed runtime release channel: $candidate")
        }
    }
}

// SFTP needs the PEM and PKCS parsers, but never EST certificate enrollment.
// Omit the EST package (including its trust-all manager) from every APK.
@CacheableTransform
abstract class SftpPkix : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val input = inputArtifact.get().asFile
        ZipFile(input).use { jar ->
            ZipOutputStream(outputs.file(input.name).outputStream().buffered()).use { output ->
                for (entry in jar.entries()) {
                    if (entry.name.startsWith("org/bouncycastle/est/")) continue
                    output.putNextEntry(ZipEntry(entry.name).apply { time = 0L })
                    jar.getInputStream(entry).use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
        }
    }
}

dependencies {
    components.withModule(libs.bcpkix.get().module.toString()) {
        allVariants { attributes { attribute(ARTIFACT_TYPE_ATTRIBUTE, "pkix-jar") } }
    }
    registerTransform(SftpPkix::class) {
        from.attribute(ARTIFACT_TYPE_ATTRIBUTE, "pkix-jar")
        to.attribute(ARTIFACT_TYPE_ATTRIBUTE, "jar")
    }
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.window)
    runtimeOnly(libs.androidx.profileinstaller)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.tracing)

    implementation(libs.androidx.media3.database)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.extractor)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.metrics.performance)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.glance)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.jaudiotagger)
    implementation(libs.smbj)
    implementation(libs.sshj)
    implementation(libs.bouncycastle)
    implementation(libs.bcpkix)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    constraints {
        androidTestImplementation(libs.androidx.test.espresso.core)
        libs.bundles.runtime.upgrades.get().forEach { implementation(it) }
        implementation(libs.kotlinx.serialization.core) {
            because("Align Navigation and Room serializers on the current stable runtime ABI.")
        }
        implementation(libs.bouncycastle) {
            because("Keep the SMB cryptography provider on its current stable security release.")
        }
        implementation(libs.bcutil) {
            because("Keep SSH cryptography modules aligned with the Bouncy Castle provider.")
        }
    }
    ksp(libs.androidx.room.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugRuntimeOnly(libs.leakcanary.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.glance.testing)
    androidTestImplementation(libs.androidx.glance.appwidget.testing)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestUtil(libs.androidx.test.orchestrator)
    androidTestImplementation(libs.androidx.room.testing)
}

tasks.configureEach {
    if (name == "connectedDebugAndroidTest") {
        val selectedTests = instrumentationTestClass
        val resultsDirectory = layout.buildDirectory.dir("outputs/androidTest-results/connected/debug")
        val runMarker = layout.buildDirectory.file("tmp/connectedDebugAndroidTest/result-check-start")
        doFirst {
            runMarker.get().asFile.apply {
                parentFile.mkdirs()
                writeText(System.currentTimeMillis().toString())
            }
        }
        doLast {
            val startedAt = runMarker.get().asFile.readText().toLong()
            val results = resultsDirectory.get().asFile.walkTopDown()
                .filter { it.isFile && it.name.startsWith("TEST-") && it.extension == "xml" }
                .toList()
            requireFreshInstrumentationResults(results, startedAt, selectedTests)
        }
    } else if (name == "installBenchmark") {
        mustRunAfter(":requirePhysicalPerformanceDevice")
    } else if (name == "installProfile") {
        mustRunAfter(":requirePhysicalPerformanceDevice")
        mustRunAfter(":macrobenchmark:connectedBenchmarkAndroidTest")
    }
}

tasks.register<Exec>("queryPlanCheck") {
    group = "verification"
    description = "Runs the focused device-backed Room query-plan qualification test."
    workingDir(rootProject.projectDir)
    commandLine(
        rootProject.file("gradlew").absolutePath,
        "--no-daemon",
        ":app:connectedDebugAndroidTest",
        "-P$ANDROID_TEST_CLASS_PROPERTY=$ROOM_QUERY_PLAN_TEST_CLASS",
        "-PintegrityQualificationCertSha256=$qualificationSigningCertificateSha256",
        "-PintegrityQualificationToolPackage=$qualificationToolPackage",
        "--console=plain",
    )
    mustRunAfter("connectedDebugAndroidTest")
}

val checkHiddenApiUsage = tasks.register<HiddenApiUsageCheckTask>("checkHiddenApiUsage") {
    projectDirectory.set(layout.projectDirectory)
    sourceFiles.from(
        fileTree("src/main/java") {
            include("**/*.kt", "**/*.java")
        },
        fileTree("src/main/cpp") {
            include("**/*.cpp", "**/*.h", "**/*.c", "**/*.cc", "**/*.hpp")
        },
    )
    riskyPatterns.set(
        listOf(
            "com.android.internal",
            "android.os.SystemProperties",
            "VMRuntime",
            "sun.misc.Unsafe",
            "setAccessible",
            "getDeclaredMethod",
            "getDeclaredField",
            "android.os.MessageQueue",
            "MessageQueue::class",
            "MessageQueue.class",
            "java.lang.reflect.Modifier",
            "GetMethodID",
            "GetFieldID",
            "FindClass",
            "RegisterNatives",
            "dlopen",
            "dlsym",
            "__system_property_get",
        ),
    )
}

val checkDeprecatedAndroidApiUsage = tasks.register<DeprecatedAndroidApiUsageCheckTask>("checkDeprecatedAndroidApiUsage") {
    projectDirectory.set(layout.projectDirectory)
    sourceFiles.from(
        fileTree("src/main/java") {
            include("**/*.kt", "**/*.java")
        },
    )
}

tasks.named("check") {
    dependsOn(checkHiddenApiUsage)
    dependsOn(checkDeprecatedAndroidApiUsage)
}

val checkArchitectureBoundaries = tasks.register<ArchitectureBoundaryCheckTask>("checkArchitectureBoundaries") {
    sourceFiles.from(
        fileTree("src/main") {
            include("**/*.kt", "**/*.java", "**/*.xml")
        },
    )
}

val checkResourceStructure = tasks.register<ResourceStructureCheckTask>("checkResourceStructure") {
    resourceFiles.from(
        fileTree("src/main/res"),
        fileTree("src/debug/res"),
        fileTree("src/release/res"),
    )
    assetFiles.from(
        fileTree("src/main/assets"),
        fileTree("src/debug/assets"),
        fileTree("src/release/assets"),
    )
    sourceFiles.from(
        fileTree("src/main/java") {
            include("**/*.kt")
        },
    )
    profileFiles.from(
        fileTree("src/main/baselineProfiles") {
            include("*.txt")
        },
    )
}

tasks.named("check") {
    dependsOn(checkArchitectureBoundaries)
    dependsOn(checkResourceStructure)
}

val assertReleaseManifest = tasks.register<ReleaseManifestCheckTask>("assertReleaseManifest") {
    dependsOn("processReleaseManifest")
    manifestFile.set(
        layout.buildDirectory.file(
            "intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml",
        ),
    )
    backupRulesFile.set(layout.projectDirectory.file("src/main/res/xml/backup_rules.xml"))
    dataExtractionRulesFile.set(layout.projectDirectory.file("src/main/res/xml/data_extraction_rules.xml"))
    baselineProfileFile.set(layout.projectDirectory.file("src/main/baselineProfiles/baseline-prof.txt"))
    startupProfileFile.set(layout.projectDirectory.file("src/main/baselineProfiles/startup-prof.txt"))
}

val validateReleaseNativePageSize = tasks.register<NativePageSizeValidationTask>("validateReleaseNativePageSize") {
    dependsOn("assembleRelease")
    apkFile.set(layout.buildDirectory.file("release/${AppBuildConfig.Application.packageName}-release.apk"))
    minPageSize.set(16 * 1024L)
}

val assertReleaseSigning = tasks.register<ReleaseSigningCheckTask>("assertReleaseSigning") {
    dependsOn("assembleRelease")
    apkFile.set(layout.buildDirectory.file("release/${AppBuildConfig.Application.packageName}-release.apk"))
    val executable = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "apksigner.bat" else "apksigner"
    val buildToolsVersion = android.buildToolsVersion
    apkSigner.set(androidComponents.sdkComponents.sdkDirectory.map { sdk ->
        sdk.file("build-tools/$buildToolsVersion/$executable")
    })
    expectedCertificateSha256.set(officialSigningCertificateSha256)
}

val releaseArtifactInspect = tasks.register<ReleaseArtifactIntegrityTask>("releaseArtifactInspect") {
    dependsOn(
        "assembleRelease",
        "collectReleaseDependencies",
        "sdkReleaseDependencyData",
    )
    apkFile.set(layout.buildDirectory.file("release/${AppBuildConfig.Application.packageName}-release.apk"))
    mappingFile.set(layout.buildDirectory.file("outputs/mapping/release/mapping.txt"))
    dependencyInventoryFile.set(layout.buildDirectory.file("outputs/sdk-dependencies/release/sdkDependencies.txt"))
    checksumFile.set(layout.buildDirectory.file("release/${AppBuildConfig.Application.packageName}-release.apk.sha256"))
}

tasks.register("verifyReleaseReadiness") {
    dependsOn(
        "check",
        "lintRelease",
        "assembleRelease",
        assertReleaseManifest,
        assertReleaseSigning,
        checkResourceStructure,
        validateReleaseNativePageSize,
        releaseArtifactInspect,
        ":dependencyIntegrityCheck",
        ":buildHealth",
    )
}
