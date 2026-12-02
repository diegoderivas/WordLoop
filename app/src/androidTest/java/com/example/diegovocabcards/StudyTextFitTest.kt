package com.example.diegovocabcards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.diegovocabcards.ui.theme.DiegoVocabCardsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StudyTextFitTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fitsWholeWordsAndPreservesShortTextAtLargeFontScale() {
        val terms = listOf("Apple", "Beautiful", "Entrepreneurship", "Misunderstanding",
            "Get along with", "Take something for granted", "Responsabilidad", "Extraordinariamente",
            "Learn entrepreneurship")
        var defaultSize = 0f
        compose.setContent {
            DiegoVocabCardsTheme {
                val style = MaterialTheme.typography.headlineMedium
                defaultSize = style.fontSize.value
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                    Column {
                        for (term in terms) FittedStudyText(term, style, Modifier.width(180.dp))
                    }
                }
            }
        }
        fun layout(term: String): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(term).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            return results.single()
        }
        for (term in terms) {
            val result = layout(term)
            assertTrue("$term: ${result.size}, right edge ${result.getLineRight(0)}",
                (0 until result.lineCount).all { result.getLineRight(it) <= result.size.width + 1f })
            if (' ' !in term) assertEquals(term, 1, result.lineCount)
            for (line in 0 until result.lineCount - 1) {
                assertEquals(term, ' ', term[result.getLineEnd(line, visibleEnd = true)])
            }
        }
        assertEquals(defaultSize, layout("Apple").layoutInput.style.fontSize.value, 0f)
        assertEquals(defaultSize, layout("Beautiful").layoutInput.style.fontSize.value, 0f)
        assertTrue(layout("Entrepreneurship").layoutInput.style.fontSize.value < defaultSize)
        assertTrue(layout("Take something for granted").lineCount > 1)
        assertTrue(layout("Learn entrepreneurship").layoutInput.style.fontSize.value < defaultSize)
    }
}
