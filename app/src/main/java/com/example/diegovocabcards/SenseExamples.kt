package com.example.diegovocabcards

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun ExampleOptions(
    options: List<String>,
    current: String,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    options.forEachIndexed { index, candidate ->
        FilterChip(
            selected = candidate == current,
            onClick = { onSelect(candidate) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("${index + 1}. $candidate") }
        )
    }
}
