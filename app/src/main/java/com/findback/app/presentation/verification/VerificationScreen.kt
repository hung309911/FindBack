package com.findback.app.presentation.verification
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
@Composable fun VerificationScreen(id: String, state: AppState, vm: AppViewModel, onBack: () -> Unit, onHome: () -> Unit = onBack) {
    val claim = state.myClaims.find { it.id == id }
    var detail by remember { mutableStateOf("") }
    var stars by remember { mutableIntStateOf(5) }
    var comment by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(claim?.itemId, state.currentUserId) { detail = claim?.let { runCatching { vm.repository.privateDetails(it.itemId) }.getOrDefault("") }.orEmpty() }
    Page("Ownership review", onBack) {
        if (claim == null) { EmptyState("Claim unavailable", "This claim is only visible to its participants.")
            return@Page }
        val finder = claim.finderId == state.currentUserId
        Text(state.items.find { it.id == claim.itemId }?.title ?: "Item", style = MaterialTheme.typography.headlineMedium)
        Badge(claim.status.name.replace('_', ' '))
        SurfaceCard {
            Text(uiText("Private ownership evidence"), style = MaterialTheme.typography.titleLarge)
            Text(claim.answers)
            if (claim.proofImages.isNotEmpty())LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(claim.proofImages) { ItemImage(it, Modifier.size(210.dp).clip(RoundedCornerShape(16.dp)), "Private ownership evidence") } }
            if (finder && detail.isNotBlank())Info("Your saved hidden detail: $detail", Icons.Rounded.Lock)
            if (finder && claim.verificationScore != null) {ScoreRow("Evidence consistency index", claim.verificationScore)
                Text(uiText("This checklist compares hidden details, attached proof and account history. Photo age is not verified. The index is not a probability or proof of ownership."), style = MaterialTheme.typography.bodySmall)}
            Info("The finder must review unique details and evidence before approving. Approval is never automatic.", Icons.Rounded.VerifiedUser)
        }
        if (finder && claim.status in setOf(ClaimStatus.PENDING, ClaimStatus.UNDER_REVIEW)) {
            PrimaryButton("Approve this claim") { vm.action { vm.repository.reviewClaim(id, true) } }
            SecondaryButton("Decline claim") { vm.action { vm.repository.reviewClaim(id, false) } }
        }
        SecondaryButton("Open secure chat") { vm.action { val chat = vm.repository.openChat(claim.itemId, if (finder)claim.claimantId else claim.finderId)
                vm.navigate("chat/$chat") } }
        if (claim.status == ClaimStatus.APPROVED) {
            Info(if (claim.finderConfirmed)"Finder has marked the handover. The owner must confirm receipt." else "Arrange a safe meeting. Confirm only after the physical handover.")
            PrimaryButton(if (finder)"Mark as returned" else "Confirm received", enabled = if (finder)!claim.finderConfirmed else claim.finderConfirmed) { confirm = true }
        }
        if (claim.status == ClaimStatus.COMPLETED) {
            SurfaceCard(tint = MaterialTheme.colorScheme.primary.copy(alpha = .09f)) { Text(uiText("🎉 Item successfully returned"), style = MaterialTheme.typography.titleLarge)
                Text(uiText("Thank you for bringing someone's belongings home.")) }
            PrimaryButton(tr("Back to Home", "Về Trang chủ"), onClick = onHome)
            if (state.reviews.none { it.claimId == id && it.authorId == state.currentUserId }) {
                Text(uiText("Rate this return"), style = MaterialTheme.typography.titleMedium)
                Row { (1..5).forEach { value -> IconButton({stars = value}) { Icon(if (value <= stars)Icons.Rounded.Star else Icons.Rounded.StarBorder, "$value stars", tint = Warning) } } }
                Field(comment, {comment = it.take(1000)}, "Your review (optional)", multiline = true)
                PrimaryButton("Submit review") { vm.action { vm.repository.reviewReturn(id, stars, comment)
                        vm.message("Your review has been saved.") } }
            } else Info("You have reviewed this return. Thank you!")
        }
    }
    if (confirm && claim != null)ConfirmDialog(if (claim.finderId == state.currentUserId)"Confirm handover?" else "Confirm you received it?", "Only confirm after the physical item has changed hands.", {confirm = false}, {confirm = false;vm.action { vm.repository.confirmReturn(id) }})
}
