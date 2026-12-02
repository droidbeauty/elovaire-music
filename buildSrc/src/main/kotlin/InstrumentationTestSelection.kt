const val ANDROID_TEST_CLASS_PROPERTY = "app.androidTestClass"
const val ROOM_QUERY_PLAN_TEST_CLASS =
    "elovaire.music.droidbeauty.app.data.library.db.RoomQueryPlanQualificationTest"
const val BASELINE_PROFILE_TEST_CLASS =
    "elovaire.music.droidbeauty.app.macrobenchmark.BaselineProfileGenerator"

fun normalizedInstrumentationTestClass(value: String?): String? {
    return value?.trim()?.takeIf(String::isNotBlank)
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
