package com.example.diegovocabcards

import android.app.Application
import android.database.sqlite.SQLiteException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.diegovocabcards.data.LibrarySettings
import com.example.diegovocabcards.data.Card
import com.example.diegovocabcards.data.VocabularyDatabase
import com.example.diegovocabcards.review.SmartReviewSettings
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.util.UUID

internal enum class AfterSave { Library, AnotherCard, AnotherSense, Study }
internal data class SavedCard(val card: Card, val next: AfterSave)

internal class VocabularyModel(app: Application, private val database: VocabularyDatabase) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, VocabularyDatabase.get(app))

    private val dao = database.vocabulary()
    val backup = database.backup()
    fun configure(fallback: LibrarySettings, change: (LibrarySettings) -> LibrarySettings) {
        viewModelScope.launch {
            database.withTransaction {
                backup.configure(change(backup.settings() ?: fallback))
            }
        }
    }
    fun configureSmartReview(change: (SmartReviewSettings) -> SmartReviewSettings) {
        viewModelScope.launch {
            database.withTransaction {
                backup.configureSmartReview(change(backup.smartReview() ?: SmartReviewSettings.NewInstallation))
            }
        }
    }
    val reviews = database.reviews()

    val guideScope get() = viewModelScope
    val cards = dao.cards()
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf<SavedCard?>(null)
        private set
    var failedId by mutableStateOf<String?>(null)
        private set

    suspend fun saveMissingGuide(card: Card, note: UsageNote): Boolean =
        dao.saveMissingGuide(card.id, card.english, card.spanish, card.definition, card.senseCategories,
            card.example, card.generatedExamples, note.forStorage()) == 1

    suspend fun saveUsageGuide(card: Card, expected: String, note: String): Boolean =
        dao.replaceGuide(card.id, card.english, card.spanish, card.definition, card.senseCategories, expected, note) == 1

    suspend fun importCards(incoming: List<Card>): Int = database.withTransaction {
        fun Card.meaningKey() = listOf(senseText(english), language, senseText(spanish), senseText(definition))
        val existing = dao.cards().first().mapTo(mutableSetOf()) { it.meaningKey() }
        var added = 0
        for (card in incoming) {
            if (!existing.add(card.meaningKey())) continue
            dao.save(UUID.randomUUID().toString(), card.english, card.spanish, card.example,
                card.tags.joinToString(","), card.definition, card.synonyms, card.senseCategories,
                card.source, card.usageNote, card.generatedExamples, card.ipa, card.ipaSource, card.language)
            added++
        }
        added
    }

    suspend fun deleteSense(id: String) = dao.deleteSense(id)

    fun acknowledgeSave() { saved = null }

    fun save(card: Card, next: AfterSave, pendingGuide: kotlinx.coroutines.Deferred<UsageNoteResult>? = null) {
        if (saving || saved != null) return
        saving = true
        failedId = null
        viewModelScope.launch {
            try {
                dao.save(card.id, card.english, card.spanish, card.example, card.tags.joinToString(","), card.definition, card.synonyms, card.senseCategories,
                    card.source, card.usageNote, card.generatedExamples, card.ipa, card.ipaSource, card.language)
                if (card.usageNote.isEmpty() && pendingGuide != null) {
                    viewModelScope.launch {
                        val ready = pendingGuide.await() as? UsageNoteResult.Ready ?: return@launch
                        try { saveMissingGuide(card, ready.note) } catch (_: SQLiteException) {
                            // The card is already saved. Its guide can be requested again from study.
                        }
                    }
                }
                saved = SavedCard(card, next)
            } catch (failure: SQLiteException) {
                failedId = card.id
            } finally {
                saving = false
            }
        }
    }
}
