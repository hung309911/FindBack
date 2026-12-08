package com.findback.app.presentation.createpost
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.findback.app.domain.model.*
import com.google.gson.Gson
import kotlinx.coroutines.flow.*
class ReportViewModel(private val handle: SavedStateHandle) : ViewModel() {
    private val gson = Gson()
    private val mutable = MutableStateFlow(handle.get<String>("draft")?.let { runCatching { gson.fromJson(it, ReportDraft::class.java) }.getOrNull() } ?: ReportDraft())
    val draft = mutable.asStateFlow()
    fun update(value: ReportDraft) { mutable.value = value
        handle["draft"] = gson.toJson(value) }
    fun reset(type: ItemType = ItemType.LOST) { update(ReportDraft(type = type)) }
}
