package com.findback.app.presentation.claim
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
@Composable fun ClaimScreen(id: String, state: AppState, vm: AppViewModel, onBack: () -> Unit) {
    var answer by rememberSaveable { mutableStateOf("") }
    var proof by rememberSaveable { mutableStateOf(listOf<String>()) }
    val busy by vm.busy.collectAsState()
    val item = state.items.find { it.id == id }
    Page("Verify ownership", onBack) {
        if (item == null) { EmptyState("Item not found", "Return to search and choose another report.")
            return@Page }
        Text(item.title, style = MaterialTheme.typography.headlineMedium)
        Info("Your answers and proof are only visible to you and the finder. Don't include passwords, identity numbers or payment details.", Icons.Rounded.Lock)
        Text(uiText("1  Describe a unique detail"), style = MaterialTheme.typography.titleMedium)
        Text(uiText(when (item.category) { "Phone" -> "What wallpaper, case or attached accessory would identify this phone?";"Bag", "Wallet" -> "What was inside? Describe a distinctive mark without listing sensitive ID numbers.";else -> "Describe a scratch, marking, accessory or other detail that was not shown publicly." }), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(answer, {answer = it.take(2000)}, "Your private answer", multiline = true)
        Text(uiText("2  Add evidence (optional)"), style = MaterialTheme.typography.titleMedium)
        Text(uiText("An earlier photo can help the finder compare. Cover unrelated personal information."), style = MaterialTheme.typography.bodyMedium)
        ImagePicker(proof, {proof = it}, vm::message)
        Text(uiText("3  Finder reviews your claim"), style = MaterialTheme.typography.titleMedium)
        Text(uiText("Ownership is reviewed by the finder. A match score alone cannot approve a claim."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        PrimaryButton(if (busy)"Submitting…" else "Submit claim", enabled = !busy) { vm.action { val claim = vm.repository.submitClaim(id, answer, proof)
                vm.navigate("verification/$claim") } }
    }
}
@Composable fun ClaimsScreen(state: AppState, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Page("Ownership claims", onBack) {
        if (state.myClaims.isEmpty())EmptyState("No claims yet", "Start a claim from a found item or wait for a claim on your report.", Icons.Rounded.VerifiedUser)
        state.myClaims.sortedByDescending { it.createdAt }.forEach { claim -> SurfaceCard(Modifier.fillMaxWidth().clickable { onNavigate("verification/${claim.id}") }) {
                Text(state.items.find { it.id == claim.itemId }?.title ?: "Item report", style = MaterialTheme.typography.titleMedium)
                Badge(claim.status.name.replace('_', ' '))
                Text(uiText(if (claim.finderId == state.currentUserId)"Incoming claim · review evidence" else "Your ownership claim"), style = MaterialTheme.typography.bodyMedium)
        } }
    }
}
