package com.example.diegovocabcards

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.diegovocabcards.review.SmartReviewSettings

@Composable
internal fun SmartSchedulingOptions(
    settings: SmartReviewSettings,
    update: ((SmartReviewSettings) -> SmartReviewSettings) -> Unit
) {
    Text("Smart Review Scheduling", style = MaterialTheme.typography.titleMedium)
    ReviewToggle("Sibling Dispersion",
        "Spread reviews of opposite card directions across different dates when possible.",
        settings.dispersion) { checked -> update { it.copy(dispersion = checked) } }
    ReviewToggle("Interval Fuzzing",
        "Introduce small interval variations to prevent reviews from becoming synchronized.",
        settings.fuzz) { checked -> update { it.copy(fuzz = checked) } }
    ReviewToggle("Adaptive Session Spacing",
        "Maximize the separation between related cards during study sessions.",
        settings.adaptiveSpacing) { checked -> update { it.copy(adaptiveSpacing = checked) } }
    Text("Existing due dates are kept.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ReviewToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onCheckedChange = null)
    }
}
