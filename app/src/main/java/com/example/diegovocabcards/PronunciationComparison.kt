package com.example.diegovocabcards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private fun pronunciationSource(source: String): String = when {
    source == MANUAL_IPA -> "Manual"
    source == GEMINI_IPA -> "Gemini Nano"
    "Free Dictionary API" in source -> "Free Dictionary API"
    "Wiktionary" in source -> "Wiktionary"
    else -> source.lineSequence().firstOrNull().orEmpty().ifBlank { "Source not recorded" }
}

@Composable
internal fun PronunciationComparison(
    current: String,
    currentSource: String,
    sounds: List<DictionaryPronunciation>,
    dictionaryLoading: Boolean,
    dictionaryChecked: Boolean,
    nano: EditorRequest<String>?,
    nanoUnavailable: Boolean,
    canGenerate: Boolean,
    enabled: Boolean,
    onRefresh: () -> Unit,
    onGenerate: () -> Unit,
    onApply: (String, String) -> Unit
) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ComparisonSourceTitle("Current pronunciation")
        Text(if (current.isBlank()) "No pronunciation selected"
            else "${formattedIpa(current)} · ${pronunciationSource(currentSource)}",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        val sources = sounds.groupBy { pronunciationSource(it.source) }
        for ((name, pronunciations) in sources) {
            ComparisonSourceTitle(name)
            val options = pronunciations.flatMap { sound -> ipaVariants(sound.ipa).map { it to sound.source } }
                .distinctBy { it.first }
            for ((variant, credit) in options) {
                val region = when (variant.region.lowercase()) {
                    "uk" -> "UK"
                    "us" -> "US"
                    else -> variant.region
                }
                ComparisonChoice(listOf(variant.ipa, region).filter(String::isNotBlank).joinToString(" · "),
                    formattedIpa(current) == variant.ipa && currentSource == credit, enabled) {
                    onApply(variant.ipa, credit)
                }
            }
        }
        if (dictionaryLoading) PronunciationStatus("Checking dictionaries…")
        else if (sounds.isEmpty()) PronunciationStatus("No dictionary pronunciation available for this meaning.")
        if (dictionaryChecked && !dictionaryLoading && sounds.isNotEmpty()) {
            PronunciationStatus("Dictionary check complete.")
        }
        TextButton(onClick = onRefresh, enabled = enabled && !dictionaryLoading) {
            Text("Check dictionaries again")
        }
        HorizontalDivider()
        ComparisonSourceTitle("Gemini Nano")
        val result = nano?.result
        if (!result.isNullOrBlank()) {
            ComparisonChoice("$result · British English", formattedIpa(current) == result && currentSource == GEMINI_IPA, enabled) {
                onApply(result, GEMINI_IPA)
            }
        }
        when {
            nanoUnavailable -> PronunciationStatus("Gemini Nano is unavailable on this device.")
            nano?.loading == true -> PronunciationStatus("Generating pronunciation…")
            !canGenerate -> PronunciationStatus("Enter an English expression and choose its meaning if needed.")
            else -> {
                if (result == "") PronunciationStatus("No usable IPA returned. Check that Gemini Nano is ready or edit the IPA manually.")
                TextButton(onClick = onGenerate, enabled = enabled) {
                    Text(when {
                        result == null -> "Generate with Gemini Nano"
                        result.isEmpty() -> "Retry"
                        else -> "Generate again"
                    })
                }
            }
        }
    }
}

@Composable
private fun PronunciationStatus(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
