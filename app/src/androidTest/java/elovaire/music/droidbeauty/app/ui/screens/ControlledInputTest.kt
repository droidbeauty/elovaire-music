package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.search.MAX_SEARCH_QUERY_CODE_POINTS
import elovaire.music.droidbeauty.app.ui.screens.common.EditorTextField
import elovaire.music.droidbeauty.app.ui.screens.common.InlineInputField
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ControlledInputTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    private val name = mutableStateOf("Old")
    private val submissions = mutableListOf<String>()

    private fun showField() {
        rule.setContent {
            val current = name.value
            InlineInputField(
                value = current,
                onValueChange = { name.value = it },
                placeholder = "Name",
                clearLabel = "Clear name",
                onClear = { name.value = "" },
                modifier = Modifier.testTag("name"),
                imeAction = ImeAction.Done,
                onKeyboardAction = { submissions.add(current) },
            )
        }
    }

    @Test
    fun doneInSameEventAsFinalEditSubmitsLatestName() {
        showField()
        val field = rule.onNodeWithTag("name").fetchSemanticsNode().config
        rule.runOnUiThread {
            check(field[SemanticsActions.SetText].action!!(AnnotatedString("New")))
            check(field[SemanticsActions.OnImeAction].action!!())
        }
        rule.runOnIdle { assertEquals(listOf("New"), submissions) }
    }

    @Test
    fun clearInSameEventAsEditDoesNotRestorePendingText() {
        showField()
        val field = rule.onNodeWithTag("name").fetchSemanticsNode().config
        val clear = rule.onNodeWithContentDescription("Clear name").fetchSemanticsNode().config
        rule.runOnUiThread {
            check(field[SemanticsActions.SetText].action!!(AnnotatedString("New")))
            check(clear[SemanticsActions.OnClick].action!!())
        }
        rule.runOnIdle { assertEquals("", name.value) }
        rule.onNodeWithTag("name").assertTextContains("")
    }

    @Test
    fun inlineFieldKeepsTypingWhileOwnerPublishesQuery() {
        val changes = mutableListOf<String>()
        rule.setContent {
            InlineInputField(
                value = name.value,
                onValueChange = { changes.add(it) },
                placeholder = "Search",
                inputTransformation = searchQueryInputTransformation,
                clearLabel = "Clear",
                onClear = { name.value = "" },
                modifier = Modifier.testTag("query"),
            )
        }
        val field = rule.onNodeWithTag("query")
        field.performTextReplacement("New")
        rule.runOnIdle { assertEquals(listOf("New"), changes) }
        field.assertTextContains("New")
        rule.runOnIdle { name.value = changes.single() }
        field.assertTextContains("New")
        val limit = "x".repeat(MAX_SEARCH_QUERY_CODE_POINTS - 1) + "🎧"
        field.performTextReplacement(limit + "more")
        field.assertTextContains(limit)
        rule.runOnIdle { name.value = "External" }
        field.assertTextContains("External")
        rule.runOnIdle { assertEquals(listOf("New", limit), changes) }
    }

    @Test
    fun doneUsesFilteredTextAndDoesNotRepeatTheEdit() {
        val changes = mutableListOf<String>()
        rule.setContent {
            val current = name.value
            EditorTextField(
                value = current,
                onValueChange = {
                    changes.add(it)
                    name.value = it.take(4)
                },
                label = "Preset",
                modifier = Modifier.testTag("preset"),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { submissions.add(current) },
            )
        }
        val field = rule.onNodeWithTag("preset").fetchSemanticsNode().config
        rule.runOnUiThread {
            check(field[SemanticsActions.SetText].action!!(AnnotatedString("Longer")))
            check(field[SemanticsActions.OnImeAction].action!!())
        }
        rule.onNodeWithTag("preset").assertTextContains("Long")
        rule.runOnIdle {
            assertEquals(listOf("Longer"), changes)
            assertEquals(listOf("Long"), submissions)
        }
    }
}
