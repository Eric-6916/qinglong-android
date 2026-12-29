package com.qinglong.panel.ui.cron

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider
import com.qinglong.panel.data.model.Cron
import com.qinglong.panel.data.model.CronView
import com.qinglong.panel.data.model.NewCronView
import com.qinglong.panel.data.model.ViewFilter
import com.qinglong.panel.data.repository.QinglongRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class CronListState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val query: String = "",
    val items: List<Cron> = emptyList(),
    val views: List<CronView> = emptyList(),
    val activeView: CronView? = null,
    val subscriptions: Map<Long, String> = emptyMap(),
    val label: String? = null,
    val subscription: Long? = null,
    val creating: Boolean = false,
    val createError: String? = null,
    val viewError: String? = null,
    val error: String? = null,
    val message: String? = null,
    val actionInFlight: Boolean = false,
) {
    fun subscriptionName(id: Long) = subscriptions[id] ?: "订阅 #$id"

    fun filteredItems() = items.filter { task ->
        (label == null || label in task.labels.orEmpty()) &&
            (subscription == null || task.subId == subscription)
    }
}

class CronViewModel(private val repo: QinglongRepository) : ViewModel() {

    var state by mutableStateOf(CronListState())
        private set

    private var loadJob: Job? = null

    private var metadataJob: Job? = null

    fun refresh() {
        load()
        metadataJob?.cancel()
        metadataJob = viewModelScope.launch {
            launch {
                repo.subscriptions().onSuccess { subscriptions ->
                    state = state.copy(subscriptions = subscriptions.associate {
                        it.id to (it.name?.takeIf(String::isNotBlank)
                            ?: it.alias?.takeIf(String::isNotBlank) ?: "订阅 #${it.id}")
                    })
                }
            }
            repo.cronViews().fold(
                onSuccess = { all ->
                    val views = all.filter { it.isDisabled == 0 && it.name != "全部任务" }
                    val selected = views.find { it.id == state.activeView?.id }
                    state = state.copy(views = views, viewError = null)
                    if (selected != state.activeView) selectView(selected)
                },
                onFailure = { error ->
                    state = state.copy(viewError = QinglongRepository.errorMessage(error))
                },
            )
        }
    }

    fun selectView(view: CronView?) {
        state = state.copy(activeView = view, label = null, subscription = null,
            items = emptyList(), query = "", error = null)
        load()
    }

    fun filter(label: String?, subscription: Long?) {
        state = state.copy(label = label, subscription = subscription)
    }

    fun closeCreate() {
        state = state.copy(createError = null)
    }

    fun createView(name: String, keyword: String, label: String?, subscription: Long?) {
        if (state.creating || name.isBlank()) return
        val filters = buildList {
            if (keyword.isNotBlank()) add(ViewFilter("name", "Reg", keyword.trim()))
            if (label != null) add(ViewFilter("labels", "Reg", label))
            if (subscription != null) add(ViewFilter("sub_id", "In", listOf(subscription)))
        }
        state = state.copy(creating = true, createError = null)
        viewModelScope.launch {
            repo.createView(NewCronView(name.trim(), filters)).fold(
                onSuccess = { view ->
                    metadataJob?.cancel()
                    state = state.copy(views = state.views.filterNot { it.id == view.id } + view,
                        creating = false, viewError = null, message = "已创建视图「${view.name}」")
                    selectView(view)
                },
                onFailure = { error ->
                    state = state.copy(creating = false, createError = error.message ?: "创建失败")
                },
            )
        }
    }

    fun onQueryChange(q: String) {
        state = state.copy(query = q)
        load(debounce = q.isNotBlank())
    }

    fun load(debounce: Boolean = false) {
        loadJob?.cancel()
        val first = state.items.isEmpty()
        state = state.copy(loading = first, refreshing = !first, error = null)
        loadJob = viewModelScope.launch {
            if (debounce) delay(350)
            repo.crons(state.query.ifBlank { null }, page = 0, size = 0,
                queryString = state.activeView?.queryString()).fold(
                onSuccess = { paged ->
                    state = state.copy(
                        loading = false,
                        refreshing = false,
                        items = paged.data,
                        error = null,
                    )
                },
                onFailure = { e ->
                    state = state.copy(
                        loading = false,
                        refreshing = false,
                        error = e.message ?: "加载失败",
                    )
                },
            )
        }
    }

    fun consumeMessage() {
        state = state.copy(message = null)
    }

    private fun act(label: String, block: suspend () -> Result<Unit>) {
        if (state.actionInFlight) return
        state = state.copy(actionInFlight = true)
        viewModelScope.launch {
            block().fold(
                onSuccess = {
                    state = state.copy(actionInFlight = false, message = "$label 成功")
                    load()
                },
                onFailure = { e ->
                    state = state.copy(
                        actionInFlight = false,
                        message = e.message ?: "$label 失败",
                    )
                },
            )
        }
    }

    fun run(ids: List<Long>) = act("运行") { repo.runCrons(ids) }
    fun stop(ids: List<Long>) = act("停止") { repo.stopCrons(ids) }
    fun enable(ids: List<Long>) = act("启用") { repo.enableCrons(ids) }
    fun disable(ids: List<Long>) = act("禁用") { repo.disableCrons(ids) }
    fun delete(ids: List<Long>) = act("删除") { repo.deleteCrons(ids) }

    companion object {
        fun factory(repo: QinglongRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { CronViewModel(repo) }
        }
    }
}
