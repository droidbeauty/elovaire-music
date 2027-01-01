package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.quality.captureParity
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FastScrollbarParityTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun selectionInsetMovesContentAndRailTogetherAndScrollProgressStaysLive() {
        val inset = mutableStateOf(0.dp)
        lateinit var list: androidx.compose.foundation.lazy.LazyListState
        rule.setContent {
            list = rememberLazyListState()
            Box(Modifier.size(200.dp, 280.dp)) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = list,
                    contentPadding = PaddingValues(top = 8.dp).withAnimatedTop(inset),
                ) {
                    items(100) { Box(Modifier.fillMaxWidth().height(40.dp).testTag("row-$it")) }
                }
                FastScrollbar(list, 8.dp, 0.dp, animatedTopInset = inset)
            }
        }
        val rail = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        val row = rule.onNodeWithTag("row-0")
        for (height in listOf(0.dp, 24.dp, 50.dp, 0.dp)) {
            rule.runOnIdle { inset.value = height }
            val top = row.fetchSemanticsNode().boundsInRoot.top
            assertEquals(top, rail.fetchSemanticsNode().boundsInRoot.top, 1f)
            assertEquals(with(rule.density) { (8.dp + height).toPx() }, top, 1f)
        }
        fun progress() = rail.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertEquals(0f, progress(), 0f)
        rule.runOnIdle { list.requestScrollToItem(50) }
        assertTrue(progress() in 0.5f..0.6f)
        rule.runOnIdle { list.requestScrollToItem(99) }
        assertEquals(1f, progress(), 0f)
    }

    @Test
    fun measuredSequenceMatchesSparseReference() {
        val estimator = LazyItemSizeEstimator()
        val known = mutableMapOf<Int, Int>()
        val keys = mutableMapOf<Int, Int>()
        val trace = StringBuilder()
        var previous = 0
        for (count in listOf(1_000, 10_000, 100_000, 99_999, 100_000, 4, 0, 100_000)) {
            for (step in 0..15) {
                val spacing = step % 4
                estimator.prepare(count, spacing)
                if (previous != count) known.clear()
                previous = count
                val start = when (step % 4) {
                    0 -> 0
                    1 -> count / 2
                    else -> (count - 20).coerceAtLeast(0)
                }
                for (index in start until minOf(start + 20, count)) {
                    val size = 40 + (index * 19 + step) % 70
                    val key = if (step % 4 == 3) -index - 1 else index
                    if (index in known && keys[index] != key) known.clear()
                    keys[index] = key
                    estimator.record(index, size, key)
                    known[index] = size
                }
                val average = if (known.isEmpty()) 1f else known.values.sum().toFloat() / known.size
                fun prefix(index: Int): Float {
                    val measured = known.filterKeys { it < index }
                    return measured.values.sum() + (index - measured.size) * average + index * spacing
                }
                val total = if (count == 0) 0f else prefix(count) - spacing
                assertEquals(total, estimator.estimatedTotalPx(), 0f)
                val viewport = 560f
                val travel = (total - viewport).coerceAtLeast(1f)
                val thumb = scrollbarLayout(480f, 64f, estimator.estimatedPrefixPx(start) / travel, viewport / total.coerceAtLeast(viewport))
                trace.append("$count,$step,${thumb.thumbLengthPx.toBits()},${thumb.thumbOffsetPx.toBits()}")
                for (y in listOf(-1f, 0f, 33f, 174f, 320f, 480f, 501f)) {
                    val target = travel * scrollbarFractionForPointer(y, thumb)
                    val hit = estimator.positionForOffset(target)
                    assertTrue(hit.index in 0..(count - 1).coerceAtLeast(0))
                    assertTrue(prefix(hit.index) <= target)
                    if (hit.index + 1 < count) assertTrue(prefix(hit.index + 1) > target)
                    assertEquals(if (count == 0) 0 else (target - prefix(hit.index)).toInt(), hit.offsetPx)
                    trace.append(",${hit.index}:${hit.offsetPx}")
                }
                trace.appendLine()
            }
        }
        writeTrace("scroll-sequence", trace)
    }

    @Test
    fun dragAcrossFilteringReorderResizeAndReleaseOutsideRail() {
        val count = mutableIntStateOf(100_000)
        val reversed = mutableStateOf(false)
        val compact = mutableStateOf(false)
        val grid = mutableStateOf(false)
        val trace = StringBuilder()
        var position: () -> String = { "" }
        rule.setContent {
            val size = count.intValue
            val reverse = reversed.value
            val narrow = compact.value
            val isGrid = grid.value
            CompositionLocalProvider(LocalLayoutDirection provides if (isGrid) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Box(
                    Modifier.size(if (narrow) 190.dp else 260.dp, if (narrow) 200.dp else 280.dp)
                        .background(Color.White).testTag("scroll-fixture"),
                ) {
                    if (isGrid) {
                        val state = rememberLazyGridState()
                        androidx.compose.runtime.SideEffect {
                            position = { "${state.firstVisibleItemIndex},${state.firstVisibleItemScrollOffset}" }
                        }
                        LazyVerticalGrid(GridCells.Fixed(if (narrow) 2 else 3), Modifier.fillMaxSize(), state) {
                            items(
                                count = size,
                                key = { it },
                                contentType = { "cell" },
                                span = { GridItemSpan(if (it % 11 == 0) maxLineSpan else 1) },
                            ) { index -> Cell(index) }
                        }
                        FastScrollbar(state, 0.dp, 0.dp)
                    } else {
                        val state = rememberLazyListState()
                        androidx.compose.runtime.SideEffect {
                            position = { "${state.firstVisibleItemIndex},${state.firstVisibleItemScrollOffset}" }
                        }
                        LazyColumn(Modifier.fillMaxSize(), state) {
                            items(size, key = { if (reverse) size - it - 1 else it }, contentType = { "row" }) { index ->
                                Cell(if (reverse) size - index - 1 else index)
                            }
                        }
                        FastScrollbar(state, 0.dp, 0.dp)
                    }
                }
            }
        }
        rule.mainClock.autoAdvance = false
        try {
            val node = rule.onNodeWithTag("scroll-fixture")
            val rail = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            fun checkpoint(name: String, ms: Long = 64L): Float {
                rule.mainClock.advanceTimeBy(ms)
                rule.waitForIdle()
                val value = rail.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
                assertTrue(value in 0f..1f)
                trace.appendLine("$name,${rule.runOnIdle { position() }},${value.toBits()}")
                captureParity(rule, "scroll-$name")
                return value
            }
            assertEquals(0f, checkpoint("start"), 0f)
            node.performTouchInput {
                down(Offset(width - 2f, height * 0.06f))
                moveTo(Offset(width - 2f, height * 0.4f))
            }
            assertTrue(checkpoint("grip") > 0f)
            rule.runOnIdle { count.intValue-- }
            checkpoint("filter")
            rule.runOnIdle { reversed.value = true }
            checkpoint("reorder")
            rule.runOnIdle { compact.value = true }
            checkpoint("resize")
            node.performTouchInput {
                moveTo(Offset(width * 0.4f, height * 0.85f))
                up()
            }
            checkpoint("outside")
            node.performTouchInput { click(Offset(width - 2f, 1f)) }
            checkpoint("top")
            rule.runOnIdle {
                grid.value = true
                count.intValue = 1_000
            }
            checkpoint("grid")
            node.performTouchInput { click(Offset(2f, height * 0.45f)) }
            assertTrue(checkpoint("grid-jump") > 0f)
            rule.runOnIdle { compact.value = false }
            checkpoint("grid-resize")
            checkpoint("fade", 2_032L)
            checkpoint("settled", 240L)
            checkpoint("idle", 16L)
            writeTrace("scroll-input", trace)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @androidx.compose.runtime.Composable
    private fun Cell(index: Int) {
        val color = if (index % 2 == 0) Color(0xFF8899AA) else Color(0xFFCCCCCC)
        Box(Modifier.fillMaxWidth().height((24 + index % 5 * 4).dp).background(color))
    }

    private fun writeTrace(name: String, trace: StringBuilder) {
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "parity")
        directory.mkdirs()
        File(directory, "$name.txt").writeText(trace.toString())
    }
}
