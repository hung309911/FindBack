package com.findback.app.presentation.matches

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.findback.app.core.ui.*
import com.findback.app.domain.model.AppState
import com.findback.app.domain.model.ItemStatus
import com.findback.app.presentation.AppViewModel

@Composable
fun MatchesScreen(
    state: AppState,
    vm: AppViewModel,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    matchesVm: MatchesViewModel = hiltViewModel(),
) {
    val ui by matchesVm.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(ui.error) {
        ui.error?.let {
            vm.message(it)
            matchesVm.clearError()
        }
    }

    val matches = state.myMatches
        .filter { ui.filter != "High confidence" || it.score >= 85 }
        .let { list -> if (ui.filter == "Recent") list.sortedByDescending { it.createdAt } else list }

    Column(Modifier.fillMaxSize()) {
        Box {
            ParkBackdrop(Modifier.matchParentSize())
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onBack) { Icon(Icons.Rounded.ArrowBack, "Back") }
                Text(
                    tr("AI Matches", "Gợi ý ghép đồ"),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(
                    onClick = { matchesVm.refreshMatches() },
                    enabled = !ui.isRefreshing,
                ) {
                    Icon(Icons.Rounded.Refresh, "Refresh matches")
                }
            }
        }
        if (ui.isRefreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyColumn(
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    uiText("Possible matches for your reports"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("All", "High confidence", "Recent")) { f ->
                        FilterChip(ui.filter == f, { matchesVm.selectFilter(f) }, { Text(uiText(f)) })
                    }
                }
            }
            if (matches.isEmpty()) {
                item {
                    EmptyState(
                        "No matches yet",
                        "Explore matches inside FindBack as new reports arrive.",
                        Icons.Rounded.AutoAwesome,
                    )
                }
            }
            items(matches, key = { it.id }) { match ->
                val found = state.items.find { it.id == match.foundId }
                val item = if (found?.ownerId == state.currentUserId) {
                    state.items.find { it.id == match.lostId }
                } else {
                    found
                }
                if (item != null) {
                    MatchCard(match, item) { onNavigate("match/${match.id}") }
                }
            }
            item {
                Info(
                    "Matching suggestions combine report details, semantic embeddings, and optional photos. Compare distinctive details before claiming an item.",
                    Icons.Rounded.AutoAwesome,
                )
            }
        }
    }
}

@Composable
fun MatchDetailScreen(
    id: String,
    state: AppState,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val match = state.myMatches.find { it.id == id }
    val found = state.items.find { it.id == match?.foundId }
    val counterpart = if (found?.ownerId == state.currentUserId) {
        state.items.find { it.id == match?.lostId }
    } else {
        found
    }

    Page("Match details", onBack) {
        if (match == null || found == null) {
            EmptyState(
                "Match no longer available",
                "The item may have been returned or the report closed.",
            )
            return@Page
        }
        if (counterpart != null) {
            MatchCard(match, counterpart) { onNavigate("item/${counterpart.id}") }
        }
        SurfaceCard {
            Text(uiText("Why this matches"), style = MaterialTheme.typography.titleLarge)
            val b = match.breakdown
            listOf(
                "Category" to b.category,
                "Brand" to b.brand,
                "Color" to b.color,
                "Text" to b.text,
                "Semantic AI" to b.semantic,
                "Location" to b.location,
                "Time" to b.time,
                "Image" to b.image,
            ).forEach { (name, score) ->
                if (score != null) ScoreRow(name, score)
            }
            if (b.image != null) {
                Badge("Gemini · photo similarity")
                Text(match.imageExplanation)
                Text(
                    uiText("The visual index is not a probability or proof that these are the same item."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        SurfaceCard {
            Text(uiText("Verify ownership"), style = MaterialTheme.typography.titleLarge)
            listOf(
                "Describe a unique detail",
                "Attach an earlier photo if available",
                "Let the finder review your evidence",
            ).forEachIndexed { index, step ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Badge("${index + 1}")
                    Text(uiText(step), Modifier.weight(1f))
                }
            }
        }
        if (found.ownerId == state.currentUserId) {
            PrimaryButton("Review incoming claims") { onNavigate("claims") }
        } else if (found.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED)) {
            PrimaryButton("Start claim") { onNavigate("claim/${found.id}") }
        }
        Info("A high match score does not verify a person's identity. Keep private details out of public chat.")
    }
}
