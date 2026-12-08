package com.findback.app
import androidx.lifecycle.SavedStateHandle
import com.findback.app.domain.model.*
import com.findback.app.presentation.createpost.ReportViewModel
import org.junit.Test
import org.junit.Assert.*
class ReportViewModelTest {
    @Test fun draftSurvivesRecreation() { val handle = SavedStateHandle()
        val vm = ReportViewModel(handle)
        vm.update(vm.draft.value.copy(title = "My wallet", locationName = "Library", latitude = 10.8))
        val restored = ReportViewModel(handle)
        assertEquals("My wallet", restored.draft.value.title)
        assertEquals(10.8, restored.draft.value.latitude, .0001) }
    @Test fun publishResetKeepsOnlyRequestedType() { val vm = ReportViewModel(SavedStateHandle())
        vm.update(ReportDraft(title = "Old title", images = listOf("file://old")))
        vm.reset(ItemType.FOUND)
        assertEquals(ItemType.FOUND, vm.draft.value.type)
        assertTrue(vm.draft.value.images.isEmpty())
        assertTrue(vm.draft.value.title.isBlank()) }
}
