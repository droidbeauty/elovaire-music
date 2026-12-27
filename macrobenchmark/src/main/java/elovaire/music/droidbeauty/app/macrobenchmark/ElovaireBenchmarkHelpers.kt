package elovaire.music.droidbeauty.app.macrobenchmark

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import androidx.test.uiautomator.waitForStableInActiveWindow

internal val TARGET_PACKAGE: String
    get() = InstrumentationRegistry.getArguments().getString("elovaire.targetPackage")
        ?: "elovaire.music.droidbeauty.app.benchmark"

internal val MacrobenchmarkScope.uiDevice: UiDevice
    get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

internal fun MacrobenchmarkScope.waitForAppVisible() {
    check(uiDevice.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 30_000)) {
        "App package did not become visible: $TARGET_PACKAGE"
    }
    acceptFirstLaunchStoragePermissionIfVisible()
}

internal fun MacrobenchmarkScope.waitForHomeNavigation() {
    check(uiDevice.wait(Until.hasObject(topLevelSelector("Home")), 30_000)) {
        "Home navigation did not become visible: $TARGET_PACKAGE"
    }
}

private fun MacrobenchmarkScope.findSearchInput(): UiObject2? {
    return uiDevice.findObject(By.pkg(TARGET_PACKAGE).clazz("android.widget.EditText"))
        ?: uiDevice.findObject(By.res("search_query_input"))
}

private fun MacrobenchmarkScope.ensureSearchInputVisible() {
    if (findSearchInput() != null) return
    // Reselecting the active tab uses the app's own scroll-to-top request.
    requireClickTopLevel("Search")
    repeat(4) {
        if (findSearchInput() != null) return
        uiDevice.swipe(
            uiDevice.displayWidth / 2,
            (uiDevice.displayHeight * 0.35f).toInt(),
            uiDevice.displayWidth / 2,
            (uiDevice.displayHeight * 0.7f).toInt(),
            12,
        )
        uiDevice.waitForIdle()
    }
}

private fun MacrobenchmarkScope.waitForSearchInput(): UiObject2 {
    val deadlineMs = SystemClock.uptimeMillis() + CLICK_TIMEOUT_MS
    while (SystemClock.uptimeMillis() < deadlineMs) {
        findSearchInput()?.let { return it }
        SystemClock.sleep(40L)
    }
    error("Search input did not become visible")
}

internal fun MacrobenchmarkScope.grantMediaPermission() {
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    check(uiDevice.executeShellCommand("pm grant $TARGET_PACKAGE $permission").isBlank()) {
        "Unable to grant audio access to the isolated benchmark app"
    }
}

internal fun MacrobenchmarkScope.clickDescription(description: String) {
    clickIfAvailable(By.desc(description))
}

internal fun MacrobenchmarkScope.requireClickDescription(description: String) {
    requireClick(By.desc(description), "contentDescription=$description")
}

private fun MacrobenchmarkScope.requireClickTopLevel(description: String) {
    requireClick(topLevelSelector(description), "bottom navigation destination=$description")
}

internal fun MacrobenchmarkScope.requireClickTestTag(tag: String) {
    repeat(20) {
        try {
            uiDevice.waitForIdle()
            if (uiDevice.findObject(By.res(tag)) != null) return requireClick(By.res(tag), "testTag=$tag")
            uiDevice.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.65f)
        } catch (_: StaleObjectException) {
            // The scrollable semantics node can be replaced while Compose settles a route.
        }
        uiDevice.waitForIdle()
    }
    requireClick(By.res(tag), "testTag=$tag")
}

private fun MacrobenchmarkScope.clickIfAvailable(selector: BySelector) {
    val deadlineMs = SystemClock.uptimeMillis() + CLICK_TIMEOUT_MS
    while (SystemClock.uptimeMillis() < deadlineMs) {
        val remainingMs = (deadlineMs - SystemClock.uptimeMillis()).coerceAtLeast(1L)
        uiDevice.waitForIdle()
        val node = uiDevice.wait(Until.findObject(selector), remainingMs.coerceAtMost(FIND_TIMEOUT_MS))
            ?: return
        try {
            node.clickActionable()
            return
        } catch (_: StaleObjectException) {
            // Compose replaced the semantics node between lookup and click; retry within the deadline.
        }
    }
}

private fun MacrobenchmarkScope.requireClick(selector: BySelector, label: String) {
    val deadlineMs = SystemClock.uptimeMillis() + CLICK_TIMEOUT_MS
    var lastStale: StaleObjectException? = null
    while (SystemClock.uptimeMillis() < deadlineMs) {
        val remainingMs = (deadlineMs - SystemClock.uptimeMillis()).coerceAtLeast(1L)
        uiDevice.waitForIdle()
        val node = uiDevice.wait(Until.findObject(selector), remainingMs.coerceAtMost(FIND_TIMEOUT_MS))
            ?: continue
        try {
            uiDevice.waitForIdle()
            node.clickActionable()
            uiDevice.waitForIdle()
            return
        } catch (stale: StaleObjectException) {
            lastStale = stale
        }
    }
    throw lastStale ?: error("Missing required UI element with $label")
}

private fun UiObject2.clickActionable() {
    var target: UiObject2? = this
    while (target != null && !target.isClickable) {
        target = target.parent
    }
    val actionTarget = target ?: this
    if (target != null) {
        actionTarget.click()
    } else {
        val bounds = actionTarget.visibleBounds
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .click(bounds.centerX(), bounds.centerY())
    }
}

private fun topLevelSelector(description: String): BySelector =
    By.res("bottom_nav_${description.lowercase()}")

internal val RAPID_INPUT_CADENCES_MS = longArrayOf(160L, 100L, 64L, 32L, 16L)

internal fun MacrobenchmarkScope.burstClickDescriptions(
    descriptions: List<String>,
    interInputDelayMs: Long,
) {
    var lastInputAt = SystemClock.uptimeMillis()
    descriptions.forEach { description ->
        val selector = topLevelSelector(description)
        if (uiDevice.clickWithoutIdle(selector)) {
            val now = SystemClock.uptimeMillis()
            val remaining = interInputDelayMs - (now - lastInputAt)
            if (remaining > 0L) SystemClock.sleep(remaining)
            lastInputAt = SystemClock.uptimeMillis()
        }
    }
}

private fun UiDevice.clickWithoutIdle(selector: BySelector): Boolean {
    repeat(3) {
        val target = findObject(selector) ?: return false
        try {
            target.clickActionable()
            return true
        } catch (_: StaleObjectException) {
            // Compose replaced the semantics node between lookup and click; retry without waiting for idle.
        }
    }
    return false
}

internal fun MacrobenchmarkScope.burstPressBack(
    count: Int,
    interInputDelayMs: Long,
): List<Long> {
    val samples = ArrayList<Long>(count.coerceAtLeast(0))
    repeat(count) { index ->
        uiDevice.pressBack()
        samples += SystemClock.uptimeMillis()
        if (index < count - 1 && interInputDelayMs > 0L) {
            SystemClock.sleep(interInputDelayMs)
        }
    }
    return samples
}

internal fun MacrobenchmarkScope.rapidTopLevelRouteStorm(interInputDelayMs: Long) {
    ensureAppForeground()
    val journeys = listOf(
        listOf("Albums", "Playlists", "Search", "Home"),
        listOf("Home", "Search", "Playlists", "Albums"),
        listOf("Albums", "Search", "Playlists", "Albums", "Home", "Search"),
    )
    journeys.forEach { journey ->
        burstClickDescriptions(journey, interInputDelayMs)
    }
    uiDevice.waitForIdle()
    requireClickTopLevel("Search")
    assertAppProcessIsAlive()
}

internal fun MacrobenchmarkScope.rapidOpenBackStorm(interInputDelayMs: Long) {
    burstClickDescriptions(
        descriptions = listOf("Albums", "Playlists", "Search", "Home"),
        interInputDelayMs = interInputDelayMs,
    )
    burstPressBack(count = 4, interInputDelayMs = interInputDelayMs)
    uiDevice.waitForIdle()
    ensureAppForeground()
    returnToHome()
    assertAppProcessIsAlive()
}

internal fun MacrobenchmarkScope.assertAppProcessIsAlive() {
    check(uiDevice.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), FIND_TIMEOUT_MS)) {
        "Target process is no longer visible: $TARGET_PACKAGE"
    }
}

private fun MacrobenchmarkScope.acceptFirstLaunchStoragePermissionIfVisible() {
    uiDevice.findObject(By.text("Allow storage access"))?.let { button ->
        button.click()
        uiDevice.waitForIdle()
        uiDevice.wait(Until.findObject(By.text("Allow")), 5_000)?.click()
        uiDevice.waitForIdle()
    }
}

internal fun MacrobenchmarkScope.homeJourney() {
    waitForAppVisible()
    fun scrollHome(direction: Direction) {
        val list = uiDevice.findObject(By.pkg(TARGET_PACKAGE).scrollable(true)) ?: return
        // The list extends under the player dock. Starting there pulls the player open.
        val height = list.visibleBounds.height()
        list.setGestureMargins(0, height / 6, 0, height / 4)
        list.scroll(direction, 0.7f)
    }
    scrollHome(Direction.DOWN)
    scrollHome(Direction.UP)
}

internal fun MacrobenchmarkScope.topLevelNavigationJourney() {
    returnToHome()
    listOf("Albums", "Playlists", "Search", "Home").forEach { destination ->
        requireClickTopLevel(destination)
        waitForAppVisible()
    }
}

private fun MacrobenchmarkScope.setQuery(query: String, waitForSettledResults: Boolean) {
    var lastStale: StaleObjectException? = null
    repeat(4) {
        try {
            waitForSearchInput().click()
            waitForSearchInput().text = query
            if (waitForSettledResults) uiDevice.waitForIdle()
            return
        } catch (stale: StaleObjectException) {
            lastStale = stale
        }
    }
    throw lastStale ?: error("Search input did not accept query")
}

internal fun MacrobenchmarkScope.searchJourney() {
    returnToHome()
    requireClickTopLevel("Search")
    waitForAppVisible()
    ensureSearchInputVisible()
    setQuery("a", waitForSettledResults = true)
    setQuery("ar", waitForSettledResults = true)
    setQuery("artist", waitForSettledResults = true)
    uiDevice.pressBack()
    uiDevice.waitForIdle()
    uiDevice.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.7f)
    ensureSearchInputVisible()
    setQuery("zzzzzz", waitForSettledResults = true)
    setQuery("a", waitForSettledResults = true)
    uiDevice.pressBack()
    uiDevice.waitForIdle()

    clickIfAvailable(By.desc("Show all song results"))
    uiDevice.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.7f)
    clickIfAvailable(By.text("Song name"))
    clickIfAvailable(By.text("Artist name"))
    uiDevice.pressBack()
    clickIfAvailable(By.desc("Clear search"))
    uiDevice.waitForIdle()
    pressHome()
    check(uiDevice.wait(Until.gone(By.pkg(TARGET_PACKAGE)), CLICK_TIMEOUT_MS)) {
        "App remained visible after returning to the launcher"
    }
    uiDevice.waitForIdle()
}

internal fun MacrobenchmarkScope.searchRapidInputJourney() {
    returnToHome()
    requireClickTopLevel("Search")
    waitForAppVisible()
    ensureSearchInputVisible()
    val input = waitForSearchInput()
    input.click()
    listOf("a", "ar", "art", "arti", "artist", "artist x", "zzzzzz").forEach { query ->
        findSearchInput()?.text = query
        SystemClock.sleep(35L)
    }
    uiDevice.waitForIdle()
    uiDevice.pressBack()
    pressHome()
}

internal fun MacrobenchmarkScope.playerJourney() {
    // searchJourney intentionally returns to the launcher; restore the app before probing
    // playback so a missing foreground package is not mistaken for a player-flow failure.
    startActivityAndWait()
    waitForAppVisible()
    requireClickTopLevel("Search")
    waitForAppVisible()
    ensureSearchInputVisible()
    setQuery("Playback Song", waitForSettledResults = false)
    uiDevice.wait(
        Until.findObject(By.pkg(TARGET_PACKAGE).text("Benchmark Playback Song")),
        30_000,
    ) ?: error("Playable benchmark fixture was not found in search")
    uiDevice.pressBack()
    uiDevice.waitForIdle()
    val visibleResult = uiDevice.wait(Until.findObject(By.pkg(TARGET_PACKAGE).text("Benchmark Playback Song")), CLICK_TIMEOUT_MS)
        ?: error("Playable benchmark result disappeared")
    val bounds = visibleResult.visibleBounds
    uiDevice.click(bounds.centerX(), bounds.centerY())
    waitForAppVisible()
    requireClickTopLevel("Home")
    waitForAppVisible()
    check(uiDevice.wait(Until.hasObject(By.desc("Pause")), CLICK_TIMEOUT_MS)) {
        "Fixture playback did not start"
    }
    val deadlineMs = SystemClock.uptimeMillis() + CLICK_TIMEOUT_MS
    var clickedDock = false
    while (!clickedDock && SystemClock.uptimeMillis() < deadlineMs) {
        try {
            val pauseBounds = uiDevice.findObject(By.desc("Pause"))?.visibleBounds
            val dockTitle = pauseBounds?.let { bounds ->
                uiDevice.findObjects(By.pkg(TARGET_PACKAGE).text("Benchmark Playback Song"))
                    .firstOrNull { kotlin.math.abs(it.visibleBounds.centerY() - bounds.centerY()) < bounds.height() }
            }
            dockTitle?.visibleBounds?.let { bounds ->
                clickedDock = uiDevice.click(bounds.centerX(), bounds.centerY())
            }
        } catch (_: StaleObjectException) {
            // The compact player can recompose between finding its title and reading its bounds.
        }
        if (!clickedDock) SystemClock.sleep(40L)
    }
    check(clickedDock) { "Playing fixture was not visible in the compact player" }
    waitForAppVisible()
    requireClickDescription("Minimize")
    check(uiDevice.wait(Until.gone(By.pkg(TARGET_PACKAGE).desc("Minimize")), CLICK_TIMEOUT_MS)) {
        "Player did not finish minimizing"
    }
}

internal fun MacrobenchmarkScope.routeOpenBackJourney() {
    // Minimize disappears from accessibility before the player finishes handing input back.
    check(!uiDevice.waitForStableInActiveWindow(requireStableScreenshot = false).isTimeout) {
        "Player controls did not settle after minimizing"
    }
    returnToHome()
    requireClickTopLevel("Albums")
    check(uiDevice.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).text("Genres")), CLICK_TIMEOUT_MS)) {
        "Library did not open"
    }
    requireClickDescription("Benchmark Playback Album")
    val albumBack = By.pkg(TARGET_PACKAGE).desc("Back")
    check(uiDevice.wait(Until.hasObject(albumBack), CLICK_TIMEOUT_MS)) {
        "The benchmark album did not open"
    }
    uiDevice.waitForIdle()
    uiDevice.pressBack()
    check(uiDevice.wait(Until.gone(albumBack), CLICK_TIMEOUT_MS)) {
        "The benchmark album did not close"
    }
    requireClickTopLevel("Playlists")
    waitForAppVisible()
    requireClickTopLevel("Home")
    requireClickDescription("Menu")
    requireClickTestTag("top_menu_settings")
    waitForAppVisible()
    requireClickTestTag("settings_privacy_policy")
    waitForAppVisible()
    uiDevice.pressBack()
    waitForAppVisible()
    uiDevice.pressBack()
    requireClickDescription("Menu")
    requireClickTestTag("top_menu_equalizer")
    waitForAppVisible()
    uiDevice.pressBack()
}

private fun MacrobenchmarkScope.returnToHome() {
    ensureAppForeground()
    repeat(4) {
        if (uiDevice.wait(Until.hasObject(topLevelSelector("Home")), 1_000)) {
            requireClickTopLevel("Home")
            return
        }
        uiDevice.pressBack()
        uiDevice.waitForIdle()
    }
    requireClickTopLevel("Home")
}

private fun MacrobenchmarkScope.ensureAppForeground() {
    if (!uiDevice.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), FIND_TIMEOUT_MS)) {
        startActivityAndWait()
        waitForAppVisible()
    }
}

private const val CLICK_TIMEOUT_MS = 5_000L
private const val FIND_TIMEOUT_MS = 1_000L
