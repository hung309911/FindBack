package com.findback.app.domain
import com.findback.app.domain.repository.*
import com.findback.app.domain.usecase.EvidenceAssessment
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.Assert.*
class CompletionTest {
    @Test fun unreadCountIsRecipientSpecificAndReadIsIdempotent() = runTest {
        val repo = FakeRepository()
        repo.initialize()
        repo.switchDemoUser("hung")
        repo.sendMessage("demo-chat", "Hello Alex")
        var chat = repo.state.value.chats.first {it.id == "demo-chat"}
        assertEquals(1, chat.unreadCounts["alex"])
        assertEquals(0, chat.unreadCounts["hung"]?:0)
        repo.switchDemoUser("alex")
        repo.markChatRead("demo-chat")
        repo.markChatRead("demo-chat")
        chat = repo.state.value.chats.first {it.id == "demo-chat"}
        assertEquals(0, chat.unreadCounts["alex"])
    }
    @Test fun strangerCannotClearUnreadMessages() = runTest {
        val repo = FakeRepository()
        repo.initialize()
        repo.register("Mai Nguyen", "mai@example.com", "Password123")
        assertTrue(runCatching {repo.markChatRead("demo-chat")}.isFailure)
    }
    @Test fun missingHiddenDetailCannotCreateConfidence() {assertNull(EvidenceAssessment.score("", "any answer", 5, true, 100))
        assertNull(EvidenceAssessment.score("small item", "small item", 5, true, 100))}
    @Test fun evidenceIsChecklistAndPhotosAreNotProof() {assertEquals(40, EvidenceAssessment.score("red scratch inside", "blue mark outside", 5, true, 100))
        assertEquals(60, EvidenceAssessment.score("red scratch inside", "red scratch inside", 0, false, 20))}
}
