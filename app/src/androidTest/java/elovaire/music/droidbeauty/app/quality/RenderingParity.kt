package elovaire.music.droidbeauty.app.quality

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun captureParity(rule: ComposeContentTestRule, name: String) {
    if (InstrumentationRegistry.getArguments().getString("parity") != "true") return
    rule.waitForIdle()
    val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "parity")
    check(directory.isDirectory || directory.mkdirs())
    val tree = listOf(false, true).joinToString("\n") { unmerged ->
        val roots = rule.onAllNodes(isRoot(), useUnmergedTree = unmerged)
        val nodes = roots.fetchSemanticsNodes()
        check(nodes.isNotEmpty())
        nodes.indices.joinToString("\n") { index ->
            val root = roots[index]
            if (!unmerged) {
                val image = root.captureToImage().asAndroidBitmap()
                File(directory, "$name-$index.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            root.printToString(maxDepth = Int.MAX_VALUE).replace(Regex("Node #\\d+"), "Node")
        }
    }
    File(directory, "$name.txt").writeText(tree)
    File(directory, "times.csv").appendText("$name,${rule.mainClock.currentTime}\n")
}
