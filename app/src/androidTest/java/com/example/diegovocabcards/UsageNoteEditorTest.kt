package com.example.diegovocabcards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.diegovocabcards.data.VocabularyDatabase
import com.example.diegovocabcards.ui.theme.DiegoVocabCardsTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class UsageNoteEditorTest {
    @get:Rule val compose = createComposeRule()

    private val flight = Suggestion("To begin flight.", "verb", "Dictionary", listOf("despegar"))
    private val removing = Suggestion("To remove clothing.", "verb", "Dictionary", listOf("quitarse"))
    private val note = UsageNote(
        "A plane takes off when it leaves the ground. The phrase marks the beginning of a flight.",
        "Say take off from a runway or take off for a destination.",
        listOf("The flight took off on time.", "We took off just before dawn.", "The rescue helicopter took off for the island."),
        "Land marks the end of a flight.",
        synonyms = listOf("lift off", "become airborne")
    )

    @Test fun regeneratesAndSelectsExamplesInline() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        val model = VocabularyModel(app, db)
        val replacements = listOf("The jet took off at noon.", "Our plane took off early.", "The plane took off in fog.")
        try {
            showEditor(model, lookup = { listOf(flight) }, dark = true) { prompt, _, _ ->
                UsageNoteResult.Ready(if ("Earlier example to avoid:" in prompt) note.copy(examples = replacements) else note)
            }
            waitFor(flight.definition)
            tap(flight.definition)
            waitFor("Generate again")
            compose.onNodeWithText("Example").performScrollTo().assertTextContains(note.examples.first())
            tap("Generate again")
            waitFor("2. ${replacements[1]}")
            compose.onNodeWithText("Example").performScrollTo().assertTextContains(replacements.first())
            tap("2. ${replacements[1]}")
            compose.onNodeWithText("Card details").assertDoesNotExist()
            compose.onNodeWithText("English definition").assertDoesNotExist()
            compose.onNodeWithText("Word class").performScrollTo()
            captureEmulator("wordloop-1-2-add-card-dark.png")
            tap("Save card")
            compose.waitUntil(5000) { model.saved != null }
            assertEquals(replacements[1], runBlocking { db.vocabulary().cards().first().single().example })
        } finally { disposeTestContent(); db.close() }
    }

    @Test fun editSharesExamplesAndPreservesStoredDataInLightMode() = editSharedForm(dark = false)

    @Test fun editSharesExamplesAndPreservesStoredDataInDarkMode() = editSharedForm(dark = true)

    private fun editSharedForm(dark: Boolean) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val name = "shared-editor-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(app, VocabularyDatabase::class.java, name).build()
        var db = open()
        val meaning = flight.copy(definition = "To lift off from the ground.")
        val settings = com.example.diegovocabcards.data.LibrarySettings()
        val replacements = listOf("The jet took off at noon.", "Our plane took off early.", "The plane took off in fog.")
        var calls = 0
        try {
            val original = runBlocking {
                db.vocabulary().save("flight", "take off", "despegar", "The plane took off.",
                    "travel", definition = flight.definition, synonyms = "lift off", senseCategories = "verb",
                    source = "Fixture dictionary", usageNote = "Original guide.", generatedExamples = "They took off early.",
                    ipa = "/teɪk ɒf/", ipaSource = "Fixture pronunciation")
                for (side in com.example.diegovocabcards.review.Direction.entries) {
                    db.reviews().rate("flight", side, 0, io.github.openspacedrepetition.Rating.EASY, 1_800_000_000_000L)
                }
                db.vocabulary().cards().first().single()
            }
            val before = runBlocking { db.backup().snapshot(settings) }
            val model = VocabularyModel(app, db)
            showEditor(model, lookup = { listOf(meaning) }, original = original, dark = dark) { prompt, _, _ ->
                assertTrue(meaning.definition in prompt)
                val examples = if (++calls == 1) note.examples else replacements
                UsageNoteResult.Ready(note.copy(examples = examples))
            }
            waitFor(meaning.definition)
            compose.onNodeWithText("Card details").assertDoesNotExist()
            compose.onNodeWithText("English definition").assertDoesNotExist()
            compose.onNodeWithText("Synonyms (comma-separated)").assertDoesNotExist()
            compose.onNodeWithText("Example").performScrollTo().assertTextContains(original.example)
            compose.onNodeWithText("Word class").assertExists()
            compose.onNodeWithText("Tags").assertExists()
            assertEquals(0, calls)
            tap(meaning.definition)
            tap("Generate examples")
            waitFor("3. ${note.examples.last()}")
            compose.onNodeWithText("Example").assertTextContains(original.example)
            tap("Generate again")
            waitFor("3. ${replacements.last()}")
            compose.onNodeWithText("Example").assertTextContains(original.example)
            assertEquals(2, calls)
            assertEquals(before, runBlocking { db.backup().snapshot(settings) })
            tap("2. ${replacements[1]}")
            compose.onNodeWithText("Example").assertTextContains(replacements[1])
            compose.onNodeWithText("Word class").performScrollTo()
            captureEmulator("wordloop-shared-edit-${if (dark) "dark" else "light"}.png")
            tap("Save changes")
            compose.waitUntil(5000) { model.saved != null }
            disposeTestContent()
            db.close()
            db = open()
            val after = runBlocking { db.backup().snapshot(settings) }
            val saved = after.senses.single()
            assertTrue(original.source in saved.source)
            assertTrue(GENERATED_WITH_NANO in saved.source)
            assertEquals(before.copy(senses = before.senses.map {
                it.copy(example = replacements[1], source = saved.source)
            }), after)
        } finally { disposeTestContent(); db.close(); app.deleteDatabase(name) }
    }

    @Test fun explicitlySavesRegeneratedAndManualGuidesWithoutChangingReview() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val name = "guide-replacement-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(app, VocabularyDatabase::class.java, name).build()
        var db = open()
        try {
            val original = runBlocking {
                db.vocabulary().save("a", "take off", "despegar", "The plane took off.", "travel",
                    definition = flight.definition, senseCategories = "verb", usageNote = "Original guide.")
                db.reviews().rate("a", com.example.diegovocabcards.review.Direction.ES_EN, 0,
                    io.github.openspacedrepetition.Rating.EASY, 1_800_000_000_000L)
                db.vocabulary().cards().first().single()
            }
            val before = runBlocking { db.backup().snapshot(com.example.diegovocabcards.data.LibrarySettings()) }
            showEditor(VocabularyModel(app, db), lookup = { emptyList() }, original = original) { _, _, _ ->
                UsageNoteResult.Ready(note)
            }
            tap("Usage guide")
            tap("Regenerate guide")
            waitFor(note.meaning, true)
            assertEquals("Original guide.", runBlocking { db.vocabulary().cards().first().single().usageNote })
            compose.onNodeWithText("Save guide").performScrollTo()
            captureEmulator("wordloop-1-2-guide-review-light.png")
            tap("Save guide")
            compose.waitUntil(5000) { runBlocking { db.vocabulary().cards().first().single().usageNote } == note.forStorage() }
            tap("Edit guide")
            compose.onNodeWithText("Guide text").performScrollTo().performTextReplacement("Discard this draft.")
            tap("Cancel")
            assertEquals(note.forStorage(), runBlocking { db.vocabulary().cards().first().single().usageNote })
            tap("Edit guide")
            compose.onNodeWithText("Guide text").performScrollTo().performTextReplacement("Manual flight guide.")
            tap("Save guide")
            compose.waitUntil(5000) { runBlocking { db.vocabulary().cards().first().single().usageNote } == "Manual flight guide." }
            disposeTestContent()
            db.close()
            db = open()
            assertEquals(before.copy(senses = before.senses.map { it.copy(usageNote = "Manual flight guide.") }),
                runBlocking { db.backup().snapshot(com.example.diegovocabcards.data.LibrarySettings()) })
        } finally { disposeTestContent(); db.close(); app.deleteDatabase(name) }
    }

    @Test fun savesOnlyAcceptedContentAndReopensItAlongsideManualExamples() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val name = "usage-editor-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(app, VocabularyDatabase::class.java, name).build()
        var db = open()
        try {
            val model = VocabularyModel(app, db)
            var downloaded = false
            showEditor(model, lookup = { listOf(flight) }) { prompt, download, progress ->
                assertTrue("Expression: take off" in prompt)
                assertTrue(flight.definition in prompt)
                if (!downloaded && !download) UsageNoteResult.Downloadable else {
                    if (download) progress(UsageNoteProgress.Downloading)
                    downloaded = true
                    UsageNoteResult.Ready(note)
                }
            }
            waitFor(flight.definition)
            tap(flight.definition)
            compose.onNodeWithText("Example").performScrollTo()
                .performTextInput("The plane took off yesterday.")
            tap("Usage guide")
            waitFor("Download model")
            tap("Download model")
            waitFor(note.meaning, substring = true)
            tap("Usage guide")
            compose.onNodeWithText(note.meaning).assertDoesNotExist()
            tap("Usage guide")
            waitFor(note.meaning, substring = true)
            tap("Add example 3")
            tap("Usage guide")
            compose.onNodeWithText(note.examples[2]).assertExists()
            compose.onNodeWithText("Example").assertTextContains("The plane took off yesterday.")
            tap("Usage guide")
            waitFor(note.meaning, substring = true)
            compose.onNodeWithText(note.meaning, substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Synonyms").assertExists()
            compose.onNodeWithText("lift off").assertExists()
            compose.onNodeWithText("How to use it").assertExists()
            compose.onAllNodesWithText("Examples").assertCountEquals(2)
            captureEmulator("study-polish-usage-guide-light.png")
            tap("Save card")
            compose.waitUntil(5000) { model.saved != null }
            disposeTestContent()
            db.close()
            db = open()
            val card = runBlocking { db.vocabulary().cards().first().single() }
            assertEquals("despegar", card.spanish)
            assertEquals("The plane took off yesterday.", card.example)
            assertEquals(note.examples[2], card.generatedExamples)
            assertEquals(note.forStorage(), card.usageNote)
        } finally {
            disposeTestContent()
            db.close()
            app.deleteDatabase(name)
        }
    }

    @Test fun missingFieldsUseNanoAndIntentionalRemovalSurvivesReopeningTheSense() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        try {
            val model = VocabularyModel(app, db)
            var calls = 0
            val meaning = flight.copy(spanish = emptyList())
            compose.setContent {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CardEditor(null, "take off", emptyList(), emptyList(), model,
                        lookup = { listOf(meaning, removing) }, translate = { _, _ -> null },
                        nanoOptions = { _, _, task -> if (task == SenseRequest.Translation) listOf("despegar") else emptyList() },
                        usageNotes = { _, _, _ ->
                            calls++
                            UsageNoteResult.Ready(note)
                        }) {}
                }
            }
            waitFor(meaning.definition)
            tap(meaning.definition)
            tap("Compare translations")
            waitFor("Gemini Nano")
            tap("Compare translations")
            compose.onNodeWithText("Spanish translation").assertTextContains("despegar")
            val example = compose.onNodeWithText("Example")
            example.assertTextContains(note.examples.first())
            tap("Remove example")
            tap("Change meaning")
            tap(removing.definition)
            tap("Change meaning")
            tap(meaning.definition)
            example.assertTextContains("")
            compose.onNodeWithText("Spanish translation").assertTextContains("despegar")
            assertEquals(2, calls)
        } finally { db.close() }
    }

    @Test fun lateResponsesAreDiscardedOnSenseAndExpressionChanges() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        val flightStarted = CompletableDeferred<Unit>()
        val removalStarted = CompletableDeferred<Unit>()
        val releaseFlight = CompletableDeferred<Unit>()
        val releaseRemoval = CompletableDeferred<Unit>()
        val work = Suggestion("To dismiss from employment.", "phrase", "Dictionary", listOf("ser despedido"))
        try {
            val model = VocabularyModel(app, db)
            showEditor(model, lookup = { if (it == "take off") listOf(flight, removing) else listOf(work) }) { prompt, _, _ ->
                when {
                    flight.definition in prompt -> withContext(NonCancellable) {
                        flightStarted.complete(Unit)
                        releaseFlight.await()
                        UsageNoteResult.Ready(note)
                    }
                    removing.definition in prompt -> withContext(NonCancellable) {
                        removalStarted.complete(Unit)
                        releaseRemoval.await()
                        UsageNoteResult.Ready(note.copy(meaning = "Late result for removing clothes."))
                    }
                    else -> {
                        assertTrue("Expression: get fired" in prompt && work.definition in prompt)
                        UsageNoteResult.Unavailable
                    }
                }
            }
            waitFor(flight.definition)
            tap(flight.definition)
            compose.waitUntil(5000) { flightStarted.isCompleted }
            tap("Change meaning")
            tap(removing.definition)
            releaseFlight.complete(Unit)
            compose.waitUntil(5000) { removalStarted.isCompleted }
            compose.onNodeWithText(note.meaning).assertDoesNotExist()
            compose.onNodeWithText("English word or phrase").performScrollTo().performTextReplacement("get fired")
            releaseRemoval.complete(Unit)
            waitFor(work.definition)
            tap(work.definition)
            tap("Usage guide")
            waitFor(UNSUPPORTED_GUIDE)
            tap("OK")
            compose.onNodeWithText("Late result for removing clothes.").assertDoesNotExist()
            tap("Save card")
            compose.waitUntil(5000) { model.saved != null }
            val card = runBlocking { db.vocabulary().cards().first().single() }
            assertEquals("get fired", card.english)
            assertEquals("", card.usageNote)
            assertEquals("", card.generatedExamples)
        } finally {
            releaseFlight.complete(Unit)
            releaseRemoval.complete(Unit)
            disposeTestContent()
            db.close()
        }
    }

    @Test fun rejectsSpanishMeaningAndKeepsALegacyNoteOnRegeneration() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        val ruefully = Suggestion("With regret or sorrow.", "adverb", "Dictionary", listOf("con pesar"))
        val legacy = "Dice que alguien siente pesar.\n\nHe smiled ruefully.\n\nMatiz · (omit)"
        val original = com.example.diegovocabcards.data.Card(
            "legacy", "ruefully", "con pesar", "He smiled ruefully.", emptyList(), usageNote = legacy)
        val response = """
            Meaning: A rueful smile shows that someone regrets what happened. It can carry a touch of irony when the person sees the funny side of a mistake.
            How to use it: Say smile ruefully or shake your head ruefully when accepting a disappointing outcome.
            Nuance: (omit)
            Example 1: She smiled ruefully as she read her old predictions.
            Example 2: He shook his head ruefully at the missed penalty.
            Example 3: They laughed ruefully when the repair failed again.
        """.trimIndent()
        val spanish = response.replace(
            "A rueful smile shows that someone regrets what happened. It can carry a touch of irony when the person sees the funny side of a mistake.",
            "Una sonrisa de pesar muestra arrepentimiento por lo sucedido. A veces puede tener un ligero toque de ironía.")
        try {
            val model = VocabularyModel(app, db)
            var calls = 0
            showEditor(model, lookup = { listOf(ruefully) }, original = original) { prompt, _, _ ->
                assertTrue("Expression: ruefully" in prompt && "Spanish gloss (context): con pesar" in prompt)
                validateUsageNote(if (++calls == 1) spanish else response)
                    ?.let(UsageNoteResult::Ready) ?: UsageNoteResult.Error
            }
            waitFor(ruefully.definition)
            tap(ruefully.definition)
            tap("Usage guide")
            tap("Regenerate guide")
            waitFor("Retry guide")
            compose.onNodeWithText(legacy).assertExists()
            tap("Retry guide")
            waitFor("Regenerate guide")
            compose.onNodeWithText("Nuance").assertDoesNotExist()
            compose.onNodeWithText("They laughed ruefully when the repair failed again.").assertExists()
            tap("Regenerate guide")
            waitFor("Regenerate guide")
            tap("Usage guide")
            tap("Save changes")
            compose.waitUntil(5000) { model.saved != null }
            val card = runBlocking { db.vocabulary().cards().first().single() }
            assertEquals(legacy, card.usageNote)
            assertEquals(original.example, card.example)
            assertEquals(original.spanish, card.spanish)
        } finally {
            disposeTestContent()
            db.close()
        }
    }

    @Test fun guideFinishesAfterSavingAndStartingTheNextDraft() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        try {
            val model = VocabularyModel(app, db)
            compose.setContent {
                val saved = model.saved
                androidx.compose.runtime.key(saved?.card?.id) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        CardEditor(null, if (saved == null) "take off" else "", emptyList(), emptyList(), model,
                            lookup = { listOf(flight) }, nanoOptions = { _, _, _ -> emptyList() },
                            usageNotes = { _, _, _ ->
                                started.complete(Unit)
                                release.await()
                                UsageNoteResult.Ready(note)
                            }) {}
                    }
                }
            }
            waitFor(flight.definition)
            tap(flight.definition)
            compose.waitUntil { started.isCompleted }
            tap("Save and add another")
            compose.waitUntil { model.saved?.next == AfterSave.AnotherCard }
            compose.onNodeWithText("English word or phrase").assertTextContains("")
            release.complete(Unit)
            compose.waitUntil(5000) {
                runBlocking { db.vocabulary().cards().first().singleOrNull()?.usageNote == note.forStorage() }
            }
            compose.onNodeWithText(note.meaning).assertDoesNotExist()
        } finally { release.complete(Unit); db.close() }
    }

    @Test fun duplicateNoticesExcludeSelfAndCancelledExamplesDoNotWrite() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val db = Room.inMemoryDatabaseBuilder(app, VocabularyDatabase::class.java).build()
        val visible = androidx.compose.runtime.mutableStateOf(true)
        val finish = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        try {
            runBlocking {
                db.vocabulary().save("editing", "take off", "despegar", "", "")
                db.vocabulary().save("manual", "take off", "despegar", "", "")
                db.vocabulary().save("clothes", "take off", "quitarse", "", "", definition = removing.definition,
                    senseCategories = removing.category)
            }
            val before = runBlocking { db.vocabulary().cards().first() }
            val original = before.first { it.id == "editing" }
            val model = VocabularyModel(app, db)
            compose.setContent {
                if (visible.value) Column(Modifier.verticalScroll(rememberScrollState())) {
                    CardEditor(original, original.english, emptyList(), emptyList(), model,
                        lookup = { listOf(flight, removing) }, nanoOptions = { _, _, _ -> emptyList() },
                        usageNotes = { _, _, _ ->
                            started.complete(Unit)
                            finish.await()
                            UsageNoteResult.Ready(note)
                        }) {}
                }
            }
            waitFor(flight.definition)
            tap(flight.definition)
            waitFor("Possible duplicate · View cards (2)")
            assertFalse(started.isCompleted)
            tap("Generate examples")
            compose.waitUntil { started.isCompleted }
            tap("Change meaning")
            tap(removing.definition)
            // Keep the existing Spanish translation if the editor asks before replacing it.
            if (compose.onAllNodesWithText("Keep my edits").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithText("Keep my edits").performClick()
            }
            waitFor("You already have this meaning · View cards (2)")
            compose.runOnIdle { visible.value = false }
            compose.waitForIdle()
            finish.complete(Unit)
            compose.waitForIdle()
            assertEquals(before, runBlocking { db.vocabulary().cards().first() })
        } finally { finish.complete(Unit); db.close() }
    }

    private fun showEditor(
        model: VocabularyModel,
        lookup: suspend (String) -> List<Suggestion>,
        original: com.example.diegovocabcards.data.Card? = null,
        dark: Boolean = false,
        generator: UsageNoteGenerator
    ) {
        compose.setContent {
            DiegoVocabCardsTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        Text(if (original == null) "Add card" else "Edit card",
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 16.dp))
                        CardEditor(original, "take off", emptyList(), emptyList(), model,
                            lookup = lookup, nanoOptions = { _, _, _ -> emptyList() }, usageNotes = generator) {}
                    }
                }
            }
        }
    }

    private fun tap(label: String) = compose.tapControl(label)

    private fun waitFor(label: String, substring: Boolean = false) {
        compose.waitUntil(15000) {
            compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
