package com.pengutv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as TestRow
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land")
class NavigationTest {
    @get:Rule val ui = createComposeRule()

    @Test fun backRestoresSecondControl() {
        val detail = mutableStateOf(false)
        ui.setContent {
            val holder = rememberSaveableStateHolder()
            if (detail.value) Btn("Return", { detail.value = false })
            else holder.SaveableStateProvider("movies") {
                RouteContent("movies") {
                    Column {
                        Btn("First", {}, Modifier.tvTarget("one", true))
                        Btn("Second", { detail.value = true }, Modifier.tvTarget("two"))
                    }
                }
            }
        }
        ui.onNodeWithText("First").assertIsFocused()
        ui.onNodeWithText("Second").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        ui.onNodeWithText("Second").assertIsFocused().performClick()
        ui.onNodeWithText("Return").performClick()
        ui.onNodeWithText("Second").assertIsFocused()
    }

    @Test fun typingCancelsOlderSearchWithoutTakingFocus() {
        val memory = SearchMemory()
        val started = mutableListOf<String>()
        ui.mainClock.autoAdvance = false
        ui.setContent {
            RouteContent("search") {
                SearchContent(memory, { word, _ ->
                    started.add(word)
                    if (word == "ab") delay(2000)
                    SearchPage(emptyList(), 1, false)
                }, {})
            }
        }
        ui.mainClock.advanceTimeBy(100)
        val field = ui.onNode(hasSetTextAction())
        field.performTextReplacement("a")
        ui.mainClock.advanceTimeBy(500)
        field.performTextReplacement("ab")
        ui.mainClock.advanceTimeBy(200)
        assertTrue(started.isEmpty())
        ui.mainClock.advanceTimeBy(350)
        field.performTextReplacement("abc")
        ui.mainClock.advanceTimeBy(3000)
        ui.mainClock.autoAdvance = true
        field.assertIsFocused()
        assertEquals(listOf("ab", "abc"), started)
        assertEquals(setOf("abc"), memory.pages.keys)
    }

    @Test fun rightFromRailRestoresContentWithoutSelectingAnotherTab() {
        var navigation: Screen? = null
        ui.setContent {
            RouteContent("movies") { route ->
                TestRow {
                    NavRail(Screen.Movies, route, { navigation = it })
                    Btn("Film", {}, Modifier.tvTarget("film", true))
                }
            }
        }
        val poster = ui.onNodeWithText("Film")
        poster.assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        ui.onNodeWithContentDescription("Movies").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithContentDescription("Series").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        poster.assertIsFocused()
        assertNull(navigation)
    }

    @Test fun returningToSearchKeepsTheSelectedPosterAndDoesNotRefetch() {
        val memory = SearchMemory()
        val detail = mutableStateOf(false)
        val items = (1..40).map {
            Item(null, it, "movie", "Film $it", null, null, null, null, null)
        }
        var calls = 0
        ui.setContent {
            val holder = rememberSaveableStateHolder()
            if (detail.value) Btn("Return", { detail.value = false })
            else holder.SaveableStateProvider("search") {
                RouteContent("search") {
                    SearchContent(memory, { _, _ ->
                        calls++
                        SearchPage(items, 1, false)
                    }, { detail.value = true })
                }
            }
        }
        ui.onNode(hasSetTextAction()).performTextReplacement("film")
        ui.onNodeWithText("Search").performClick()
        ui.waitForIdle()
        val grid = ui.onNode(hasScrollToIndexAction())
        grid.performScrollToIndex(30)
        val poster = ui.onNode(hasText("Film 31") and hasClickAction())
        poster.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        poster.assertIsFocused().performClick()
        ui.onNodeWithText("Return").performClick()
        poster.assertIsFocused()
        assertEquals(1, calls)
    }

    @Test fun historyAndCacheStayBounded() {
        val memory = SearchMemory()
        repeat(15) {
            memory.record("Film $it")
            memory.pages["$it"] = SearchPage(emptyList(), 1, false)
            HomeCache.byKey["$it"] = emptyList()
        }
        memory.record("film 12")
        assertEquals(10, memory.recent.size)
        assertEquals("film 12", memory.recent.first())
        assertEquals(1, memory.recent.count { it.equals("film 12", true) })
        assertEquals(5, memory.pages.size)
        assertEquals(8, HomeCache.byKey.size)
        HomeCache.byKey.clear()
    }
}
