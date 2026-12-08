package com.findback.app.presentation.search

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.domain.usecase.MockAIMatchingService
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.map.LocationButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    vm: AppViewModel,
    state: AppState,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    mode: String = "search",
    searchVm: SearchViewModel = hiltViewModel(),
) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("All") }
    var color by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("All") }
    var status by rememberSaveable { mutableStateOf(if (mode == "search") "Open" else "All") }
    var radius by rememberSaveable { mutableFloatStateOf(50f) }
    var days by rememberSaveable { mutableIntStateOf(0) }
    var filters by remember { mutableStateOf(false) }

    val settings by vm.settings.collectAsStateWithLifecycle()
    val ragUi by searchVm.uiState.collectAsStateWithLifecycle()
    var lat by rememberSaveable { mutableDoubleStateOf(10.777) }
    var lon by rememberSaveable { mutableDoubleStateOf(106.695) }
    val area by vm.area.collectAsStateWithLifecycle()

    LaunchedEffect(area) {
        area?.let {
            lat = it.first
            lon = it.second
        }
    }

    val visible = state.items.filter { item ->
        (mode != "saved" || item.id in state.savedIds) &&
            (mode != "myreports" || item.ownerId == state.currentUserId) &&
            (category == "All" || item.category == category) &&
            (type == "All" || item.type.name.equals(type, ignoreCase = true)) &&
            (status == "All" ||
                (status == "Open" && item.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED)) ||
                item.status.name.equals(status, ignoreCase = true)) &&
            (item.title + " " + item.description + " " + item.locationName).contains(query, ignoreCase = true) &&
            item.brand.contains(brand, ignoreCase = true) &&
            item.color.contains(color, ignoreCase = true) &&
            (days == 0 || item.lostOrFoundDate >= System.currentTimeMillis() - days * 86_400_000L) &&
            (radius >= 50 || area == null || MockAIMatchingService.distanceKm(lat, lon, item.latitude, item.longitude) <= radius)
    }.sortedByDescending { it.createdAt }

    fun triggerRagSearch() {
        vm.recentSearch(query)
        val parsedType = when (type.uppercase()) {
            "LOST" -> ItemType.LOST
            "FOUND" -> ItemType.FOUND
            else -> null
        }
        searchVm.askRag(
            query = query,
            filters = RagQueryFilters(
                itemType = parsedType,
                category = category.takeIf { it != "All" },
                latitude = area?.first,
                longitude = area?.second,
                radiusKm = if (radius < 50f && area != null) radius.toDouble() else null,
                daysWindow = days.takeIf { it > 0 },
                language = settings.language,
                topK = 6,
            ),
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Rounded.ArrowBack, "Back") }
            Text(
                uiText(
                    when (mode) {
                        "saved" -> "Saved items"
                        "myreports" -> "My reports"
                        else -> "Search"
                    },
                ),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
            )
            IconButton({ filters = true }) { Icon(Icons.Rounded.Tune, "Filters") }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Field(
                    value = query,
                    onValueChange = {
                        query = it
                        if (it.isBlank()) searchVm.clearRagResult()
                    },
                    label = tr("Search items, places, or describe naturally…", "Tìm đồ, địa điểm hoặc mô tả tự nhiên…"),
                    trailing = {
                        IconButton({
                            if (mode == "search" && query.isNotBlank()) triggerRagSearch()
                            else vm.recentSearch(query)
                        }) {
                            Icon(Icons.Rounded.Search, "Search")
                        }
                    },
                )
            }

            if (mode == "search") {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = { triggerRagSearch() },
                            enabled = !ragUi.isAskingRag && query.trim().length >= 2,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (ragUi.isAskingRag) {
                                    tr("Searching with Hybrid RAG…", "Đang truy xuất Hybrid RAG…")
                                } else {
                                    tr("Ask AI Search (RAG)", "Hỏi Trợ lý Tìm đồ AI (RAG)")
                                },
                            )
                        }
                        if (ragUi.ragResult != null) {
                            IconButton(onClick = { searchVm.clearRagResult() }) {
                                Icon(Icons.Rounded.Close, "Clear AI answer")
                            }
                        }
                    }
                }

                ragUi.ragError?.let { err ->
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                text = err,
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                ragUi.ragResult?.let { rag ->
                    item {
                        RagAssistantCard(
                            result = rag,
                            onOpenItem = { itemId -> onNavigate("item/$itemId") },
                        )
                    }
                }
            }

            if (query.isBlank() && mode == "search" && settings.recent.isNotEmpty()) {
                item {
                    Text(uiText("Recent searches"), style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(settings.recent) { recent ->
                            SuggestionChip({ query = recent }, { Text(recent) })
                        }
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("All") + categories) { c ->
                        FilterChip(category == c, { category = c }, { Text(uiText(c)) })
                    }
                }
            }

            item {
                Text(
                    uiText("${visible.size} reports"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (visible.isEmpty()) {
                item {
                    EmptyState(
                        "No items found",
                        "Try a wider search, another category, or use AI Search (RAG) for synonym matching.",
                    )
                }
            }

            items(visible, key = { it.id }) { item ->
                SurfaceCard(
                    Modifier.fillMaxWidth().clickable {
                        vm.recentSearch(query)
                        onNavigate("item/${item.id}")
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ItemImage(
                            item.images.firstOrNull(),
                            Modifier.size(94.dp).clip(RoundedCornerShape(16.dp)),
                            item.title,
                        )
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Badge(
                                "${item.type.name} · ${item.status.name}",
                                if (item.type == ItemType.LOST) Lost else Teal,
                            )
                            Meta(Icons.Rounded.LocationOn, item.locationName)
                        }
                    }
                }
            }
        }
    }

    if (filters) {
        ModalBottomSheet(onDismissRequest = { filters = false }) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(uiText("Search filters"), style = MaterialTheme.typography.headlineMedium)
                Field(brand, { brand = it }, "Brand")
                Field(color, { color = it }, "Color")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Lost", "Found").forEach {
                        FilterChip(type == it, { type = it }, { Text(uiText(it)) })
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf("Open", "All") + ItemStatus.entries.map {
                            it.name.lowercase().replaceFirstChar(Char::uppercase)
                        },
                    ) { s ->
                        FilterChip(status == s, { status = s }, { Text(uiText(s)) })
                    }
                }
                Text(
                    uiText(
                        if (radius >= 50) "Distance: any"
                        else if (area == null) "Choose your location to filter by distance"
                        else "Within ${radius.toInt()} km of selected area",
                    ),
                )
                Slider(radius, { radius = it }, valueRange = 1f..50f)
                LocationButton({ a, b -> lat = a; lon = b; vm.selectArea(a, b) }, vm::message)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0, 1, 7, 30).forEach { d ->
                        FilterChip(
                            days == d,
                            { days = d },
                            { Text(uiText(if (d == 0) "Any time" else "$d days")) },
                        )
                    }
                }
                PrimaryButton("Apply filters") {
                    if (radius < 50 && area == null) {
                        vm.message("Choose a location before filtering by distance.")
                    } else {
                        filters = false
                    }
                }
                TextButton({
                    brand = ""
                    color = ""
                    type = "All"
                    status = "Open"
                    radius = 50f
                    days = 0
                    category = "All"
                }) {
                    Text(uiText("Reset filters"))
                }
            }
        }
    }
}

@Composable
private fun RagAssistantCard(
    result: RagSearchResult,
    onOpenItem: (String) -> Unit,
) {
    SurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Text(
                tr("Hybrid RAG Assistant", "Trợ lý Tìm đồ Hybrid RAG"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Badge(
                text = when (result.confidence) {
                    "high" -> tr("High match", "Khớp cao")
                    "medium" -> tr("Possible", "Có thể khớp")
                    "low" -> tr("Low match", "Khớp thấp")
                    else -> tr("No match", "Chưa khớp")
                },
                color = if (result.guardrailBlocked) Lost else Teal,
            )
        }

        Text(result.answer, style = MaterialTheme.typography.bodyMedium)

        if (result.citations.isNotEmpty()) {
            HorizontalDivider()
            Text(
                tr("Grounded Sources (${result.citations.size})", "Nguồn bài đăng trích dẫn (${result.citations.size})"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            result.citations.take(5).forEach { citation ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenItem(citation.itemId) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(citation.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                buildString {
                                    append(citation.locationName.ifBlank { tr("Approximate area", "Khu vực gần đúng") })
                                    citation.distanceKm?.let { d -> append(" · %.1f km".format(d)) }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (result.followUpQuestions.isNotEmpty()) {
            Text(
                result.followUpQuestions.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
