package com.example.diegovocabcards

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.diegovocabcards.data.VocabularyDatabase
import com.example.diegovocabcards.review.Direction
import com.example.diegovocabcards.review.SmartReviewSettings
import com.example.diegovocabcards.ui.theme.DiegoVocabCardsTheme
import io.github.openspacedrepetition.Rating
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ReviewBatchTest {
    @get:Rule val compose = createComposeRule()
    private val restoration = StateRestorationTester(compose)
    private val quick = "Quick review · up to 10 questions"
    private val clock = object : Clock() {
        @Volatile var now = Instant.parse("2026-11-23T12:00:00Z")
        override fun instant(): Instant = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId): Clock = Clock.fixed(now, zone)
    }
    private val later = "Remaining words will be available in a later session."

    @Test fun emptyHomeOffersOnboardingAndTwoTabs() = withApp {
        waitFor("Welcome to WordLoop")
        compose.onNodeWithText("Review").assertDoesNotExist()
        compose.onNodeWithText("Start review").assertDoesNotExist()
        compose.onNodeWithText("Library").assertExists()
    }

    @Test fun adaptiveQuickAndStartRespectRecentRatingsAcrossSessions() = withApp(adaptive = true) { db ->
        runBlocking { db.vocabulary().save("a", "seed", "semilla", "", "") }
        tap("Quick review · 1 question")
        tap("Show answer")
        tap("Again")
        waitFor("Answered: 1")
        tap("Back to Home")
        waitFor("Some words are spaced until the next study day.")
        compose.onNodeWithText("Start review").assertIsNotEnabled()
        compose.onNodeWithText(quick).assertIsNotEnabled()
        assertEquals(1, runBlocking { db.backup().countEvents() })
    }

    @Test fun smartSettingsInLightMode() = checkSmartSettings(false)
    @Test fun smartSettingsInDarkMode() = checkSmartSettings(true)

    private fun checkSmartSettings(dark: Boolean) = withApp(dark = dark) { db ->
        runBlocking { db.backup().configureSmartReview(SmartReviewSettings()) }
        waitFor("Welcome to WordLoop")
        compose.onNodeWithContentDescription("Settings").performClick()
        val header = compose.onNodeWithText("Smart Review Scheduling")
        header.performScrollTo().assertIsDisplayed()
        val fuzz = compose.onNode(hasText("Interval Fuzzing") and isToggleable())
        fuzz.performScrollTo().assertIsOff().performClick()
        compose.waitUntil(5000) { runBlocking { db.backup().smartReview() } == SmartReviewSettings(fuzz = true) }
        fuzz.assertIsOn()
        captureEmulator(if (dark) "smart-review-settings-dark.png" else "smart-review-settings-light.png")
    }

    @Test fun startReviewDefersReversalsWhenOnlyFiveDistinctWordsAreAvailable() = withApp { db ->
        runBlocking {
            repeat(5) { db.vocabulary().save("sense-$it", "Term $it", "Translation $it", "", "") }
        }
        tap("Start review")
        repeat(5) {
            tap("Show answer")
            tap("Easy")
        }
        waitFor("Answered: 5")
        compose.onNodeWithText("5 questions left for another session").assertExists()
    }

    @Test fun fullReviewUsesAllQuestionsAndQuickNeverExpands() = withApp { db ->
        runBlocking {
            repeat(10) { db.vocabulary().save("sense-$it", "Term $it", "Translation $it", "", "") }
        }
        tap("Start review")
        waitFor("1 of 20", substring = true)
        compose.onNodeWithContentDescription("Back").performClick()
        tap("Quick review · 10 questions")
        waitFor("1 of 10", substring = true)
        runBlocking { db.vocabulary().save("late", "Late card", "Tarjeta tardía", "", "") }
        repeat(10) {
            waitFor("${it + 1} of 10", substring = true)
            tap("Show answer")
            tap(if (it == 0) "Again" else "Easy")
        }
        waitFor("Answered: 10")
        compose.onNodeWithText("12 questions available").assertExists()
        assertEquals(10, runBlocking { db.backup().countEvents() })
        tap("Continue review")
        waitFor("11 of 22", substring = true)
        var scored = 10
        while (true) {
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Show answer").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Review complete").fetchSemanticsNodes().isNotEmpty()
            }
            if (compose.onAllNodesWithText("Review complete").fetchSemanticsNodes().isNotEmpty()) break
            assertTrue(scored < 22)
            tap("Show answer")
            tap("Easy")
            scored++
            compose.waitUntil(5000) { runBlocking { db.backup().countEvents() }.toInt() == scored }
        }
        waitFor("Answered: $scored")
        assertTrue(scored in 12..22)
        if (scored == 22) compose.onNodeWithText("No questions due.").assertExists()
        else compose.onNodeWithText(later).assertExists()
    }

    @Test fun quickStopsAfterThreeDistinctWords() = withApp { db ->
        seedMixed(db)
        runBlocking { db.vocabulary().save("d", "mist", "niebla", "", "") }
        tap("Quick review · 3 questions")
        repeat(3) {
            waitFor("${it + 1} of 3", substring = true)
            tap("Show answer")
            tap("Easy")
        }
        waitFor("Answered: 3")
        compose.onNodeWithText("5 questions left for another session").assertExists()
        compose.onNodeWithText(later).assertExists()
        captureEmulator("review-word-gap-summary-light.png")
    }

    @Test fun quickDeleteShrinksTheBatchWithoutScoringOrReplacingTheQuestion() = withApp { db ->
        seedMixed(db)
        runBlocking { db.vocabulary().save("d", "mist", "niebla", "", "") }
        val retained = runBlocking { db.reviews().latest("a", Direction.EN_ES) }
        tap("Quick review · 3 questions")
        waitFor("1 of 3", substring = true)
        tap("Show answer")
        tap("Easy")
        waitFor("2 of 3", substring = true)
        openDelete()
        val removed = runBlocking { db.vocabulary().cards().first() }.single { card ->
            compose.onAllNodesWithText("Delete “${card.english} → ${card.spanish}”?").fetchSemanticsNodes().isNotEmpty()
        }
        tap("Delete")
        waitFor("2 of 2", substring = true)
        tap("Show answer")
        tap("Easy")
        waitFor("Answered: 2")
        assertEquals(setOf("a", "b", "c", "d") - removed.id, runBlocking { db.vocabulary().cards().first().map { it.id }.toSet() })
        if (removed.id != "a") assertTrue(runBlocking { db.reviews().recent("a", Direction.EN_ES).contains(retained) })
    }

    @Test fun againWaitsForItsIntervalEvenAfterTenWordsAndAnEditorRoundTrip() = withApp { db ->
        runBlocking {
            val dao = db.vocabulary()
            dao.save("00", "mist", "niebla", "", "")
            dao.save("01", "spare", "sobra", "", "")
            for (i in 2..12) dao.save(i.toString().padStart(2, '0'), "term $i", "gloss $i", "", "")
        }
        tap("Advanced options")
        tap("Spanish → English")
        waitFor("1 of 13", substring = true)
        tap("Show answer")
        tap("Again")
        waitFor("2 of 13", substring = true)
        val first = runBlocking { db.reviews().schedules().first().single() }
        val retryText = runBlocking { db.vocabulary().cards().first().single { it.id == first.senseId }.spanish }
        openDelete()
        tap("Delete")
        waitFor("2 of 12", substring = true)
        tap("Show answer")
        tap("Edit card")
        compose.onNodeWithText("Spanish translation").performScrollTo().performTextReplacement("editado")
        tap("Save changes")
        waitFor("editado")
        restoration.emulateSavedInstanceStateRestore()
        waitFor("editado")
        compose.onNodeWithText("Show answer").assertDoesNotExist()
        tap("Easy")
        for (i in 3..11) {
            waitFor("$i of 12", substring = true)
            tap("Show answer")
            tap("Easy")
        }
        waitFor("12 of 12", substring = true)
        assertEquals(1, runBlocking { db.reviews().recent(first.senseId, Direction.ES_EN).size })
        val due = first.dueAt
        clock.now = Instant.ofEpochMilli(due)
        tap("Show answer")
        tap("Easy")
        waitFor(retryText)
        tap("Show answer")
        tap("Easy")
        waitFor("Answered: 13")
        assertEquals(2, runBlocking { db.reviews().recent(first.senseId, Direction.ES_EN).size })
    }

    @Test fun lastManualCardCanBeDeletedBeforeRevealAfterAWriteFailure() = withApp { db ->
        runBlocking { db.vocabulary().save("ja", "bloom", "咲く", "", "", language = "ja") }
        tap("Manual practice")
        tap("Start practice")
        openDelete()
        waitFor("Delete “bloom → 咲く”?")
        tap("Cancel")
        compose.onNodeWithText("Show answer").assertIsDisplayed()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER reject_delete BEFORE DELETE ON Sense BEGIN SELECT RAISE(ABORT, 'test'); END")
        openDelete()
        tap("Delete")
        waitFor("Could not delete the card. Please try again.")
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_delete")
        tap("Delete")
        waitFor("Practice complete")
        assertTrue(runBlocking { db.vocabulary().cards().first().isEmpty() })
        assertEquals(0, runBlocking { db.backup().countEvents() })
    }

    @Test fun lastScheduledCardCanBeDeletedBeforeReveal() = withApp { db ->
        runBlocking { db.vocabulary().save("ja", "bloom", "咲く", "", "", language = "ja") }
        tap("Start review")
        openDelete()
        tap("Delete")
        waitFor("Answered: 0")
        compose.onNodeWithText("No questions due.").assertIsDisplayed()
    }

    @Test fun lightStudyAndLibrary() = inspect(false)
    @Test fun darkStudyAndLibrary() = inspect(true)

    private fun inspect(dark: Boolean) = withApp(dark) { db ->
        seedMixed(db)
        val mode = if (dark) "dark" else "light"
        waitFor("6 questions")
        compose.onNodeWithText("Start review").assertIsDisplayed()
        compose.onNodeWithText("Quick review · 2 questions").assertIsDisplayed()
        captureEmulator("quick-review-home-$mode.png")
        tap("Library")
        waitFor("despedir")
        compose.onNodeWithText("Verb").assertIsDisplayed()
        compose.onNodeWithText("Noun").assertIsDisplayed()
        captureEmulator("quick-review-library-$mode.png")
        compose.onNodeWithText("Next review").assertExists()
        tap("Home")
        compose.onNodeWithText("Today’s review").assertIsDisplayed()
        compose.onNodeWithText("Quick review · 2 questions").assertIsDisplayed()
        tap("Quick review · 2 questions")
        openDelete()
        tap("Cancel")
        compose.onNodeWithText("Delete “fire → fuego”?").assertDoesNotExist()
        compose.onNodeWithText("Show answer").assertIsDisplayed()
        captureEmulator("quick-review-study-$mode.png")
        tap("Show answer")
        compose.onNodeWithContentDescription("Delete card").assertIsDisplayed()
        captureEmulator("quick-review-revealed-$mode.png")
    }

    private fun seedMixed(db: VocabularyDatabase) = runBlocking {
        val dao = db.vocabulary()
        dao.save("a", "fire", "fuego", "The fire spread.", "", senseCategories = "noun", ipa = "/faɪə/")
        dao.save("b", "fire", "despedir", "", "", senseCategories = "verb")
        dao.save("c", "bloom", "咲く", "", "", language = "ja")
        for (id in listOf("a", "b")) for (side in Direction.entries) {
            db.reviews().rate(id, side, 0, Rating.GOOD, clock.millis() - 86_400_000)
        }
    }

    private fun openDelete() {
        compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("Delete card").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Delete card").assertIsDisplayed().performClick()
    }

    private fun waitFor(label: String, substring: Boolean = false) {
        compose.waitUntil(5000) { compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tap(label: String) {
        compose.waitUntil(5000) { compose.onAllNodes(hasText(label) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.tapControl(label)
    }

    private fun withApp(dark: Boolean = false, adaptive: Boolean = false, actions: (VocabularyDatabase) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        val model = VocabularyModel(app, db)
        val visible = mutableStateOf(true)
        try {
            restoration.setContent {
                if (visible.value) DiegoVocabCardsTheme(darkTheme = dark) {
                    val view = androidx.compose.ui.platform.LocalView.current
                    androidx.compose.runtime.SideEffect {
                        (view.context as? android.app.Activity)?.window?.let { window ->
                            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                                isAppearanceLightStatusBars = !dark
                                isAppearanceLightNavigationBars = !dark
                            }
                        }
                    }
                    val smartFlow = androidx.compose.runtime.remember(db) { db.backup().observeSmartReview() }
                    val stored by smartFlow.collectAsState(initial = null)
                    VocabCardsApp(if (dark) Appearance.Dark else Appearance.Light, model,
                        clock = clock, automaticSpeech = false,
                        smartReview = stored ?: SmartReviewSettings(adaptiveSpacing = adaptive),
                        onSmartReviewChange = model::configureSmartReview) {}
                }
            }
            actions(db)
        } finally {
            compose.runOnIdle { visible.value = false }
            compose.waitForIdle()
            db.close()
        }
    }
}
