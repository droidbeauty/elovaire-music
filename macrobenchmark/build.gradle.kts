plugins {
    alias(libs.plugins.android.test)
}

android {
    namespace = AppBuildConfig.Application.macrobenchmarkNamespace
    compileSdk {
        version = release(AppBuildConfig.Android.compileSdk) {
            minorApiLevel = AppBuildConfig.Android.compileSdkMinor
        }
    }
    experimentalProperties["android.experimental.self-instrumenting"] = true

    testOptions {
        resultsDir = rootProject.file("logs/macrobenchmark/androidTest-results").absolutePath
        reportDir = rootProject.file("logs/macrobenchmark/androidTests").absolutePath
    }

    sourceSets.getByName("main").assets.directories.add("../app/src/androidTest/assets")

    val runBenchmarks = providers.gradleProperty("app.runMacrobenchmarks")
        .orElse(
            providers.provider {
                    val requestedTasks = gradle.startParameter.taskNames
                    requestedTasks
                        .any { taskName ->
                            taskName.endsWith("generateBaselineProfile") ||
                                taskName.endsWith("performanceQuality") ||
                                taskName.endsWith("benchmarkMetricQualityCheck") ||
                                taskName.endsWith("technicalQualification") ||
                                taskName.endsWith(":macrobenchmark:connectedCheck") ||
                                taskName.endsWith(":macrobenchmark:connectedBenchmarkAndroidTest") ||
                                taskName.endsWith(":macrobenchmark:connectedProfileAndroidTest") ||
                                taskName.endsWith(":macrobenchmark:connectedDebugAndroidTest")
                        }
                        .toString()
            },
        )
    val requestedTasks = gradle.startParameter.taskNames
    val profileGenerationOnly = requestedTasks.any { it.endsWith("generateBaselineProfile") } &&
        requestedTasks.none {
            it.endsWith("performanceQuality") ||
                it.endsWith("benchmarkMetricQualityCheck") ||
                it.endsWith("technicalQualification") ||
                it.endsWith(":macrobenchmark:connectedCheck") ||
                it.endsWith(":macrobenchmark:connectedBenchmarkAndroidTest") ||
                it.endsWith(":macrobenchmark:connectedDebugAndroidTest")
        }
    val benchmarkIterations = providers.gradleProperty("app.benchmarkIterations").orNull
    val baselineProfileStableIterations = providers.gradleProperty("app.baselineProfileStableIterations").orNull

    defaultConfig {
        minSdk = AppBuildConfig.Android.minSdk
        targetSdk = AppBuildConfig.Android.targetSdk
        testInstrumentationRunner = AppBuildConfig.Testing.instrumentationRunner
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] =
            "NOT-SELF-INSTRUMENTING"
        (normalizedInstrumentationTestClass(providers.gradleProperty(ANDROID_TEST_CLASS_PROPERTY).orNull)
            ?: if (profileGenerationOnly) "elovaire.music.droidbeauty.app.macrobenchmark.BaselineProfileGenerator" else null)
            ?.let { testInstrumentationRunnerArguments["class"] = it }
        testInstrumentationRunnerArguments["elovaire.runBenchmarks"] = runBenchmarks.get()
        benchmarkIterations?.let { value ->
            testInstrumentationRunnerArguments["elovaire.benchmarkIterations"] = value
        }
        baselineProfileStableIterations?.let { value ->
            testInstrumentationRunnerArguments["elovaire.baselineProfileStableIterations"] = value
        }
    }

    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = getByName("debug").signingConfig
            matchingFallbacks += "release"
        }
        create("profile") {
            isDebuggable = true
            signingConfig = getByName("debug").signingConfig
            matchingFallbacks += "release"
        }
    }

    targetProjectPath = ":app"
}

androidComponents {
    beforeVariants(selector().all()) { variantBuilder ->
        variantBuilder.enable = variantBuilder.buildType == "benchmark" || variantBuilder.buildType == "profile"
    }
    onVariants(selector().all()) { variant ->
        variant.instrumentationRunnerArguments.put(
            "elovaire.targetPackage", "${AppBuildConfig.Application.packageName}.${variant.buildType}",
        )
        val selectedClass = normalizedInstrumentationTestClass(
            providers.gradleProperty(ANDROID_TEST_CLASS_PROPERTY).orNull,
        )
        if (variant.buildType == "profile") {
            variant.instrumentationRunnerArguments.put(
                "class", profileInstrumentationTestClass(gradle.startParameter.taskNames, selectedClass),
            )
        } else if (variant.buildType == "benchmark" && selectedClass == null) {
            variant.instrumentationRunnerArguments.put(
                "notClass", BASELINE_PROFILE_TEST_CLASS,
            )
        }
    }
}

val compilationToolchain = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(AppBuildConfig.Java.toolchainVersion))
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.UsesKotlinJavaToolchain>().configureEach {
    kotlinJavaToolchain.toolchain.use(compilationToolchain)
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
}
tasks.withType<JavaCompile>().configureEach {
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion.set(JavaLanguageVersion.of(AppBuildConfig.Java.toolchainVersion))
    })
}

val markProfileRun = tasks.register<MarkProfileRunTask>("markProfileRun") {
    markerFile.set(layout.buildDirectory.file("profile-qualification/run-marker"))
}

tasks.configureEach {
    if (name == "connectedBenchmarkAndroidTest") {
        dependsOn(":app:installBenchmark")
        mustRunAfter(":app:installBenchmark")
        mustRunAfter(":requirePhysicalPerformanceDevice")
    } else if (name == "connectedProfileAndroidTest") {
        dependsOn(markProfileRun, ":app:installProfile")
        mustRunAfter(":app:installProfile")
        mustRunAfter("connectedBenchmarkAndroidTest")
        mustRunAfter(":requirePhysicalPerformanceDevice")
    }
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.junit)
}
