package com.qinglong.panel.ui.cron

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun CronViewBar(state: CronListState, vm: CronViewModel) {
    var showCreate by rememberSaveable { mutableStateOf(false) }
    val labels = remember(state.items) {
        state.items.flatMap { it.labels.orEmpty() }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val subscriptions = remember(state.items, state.subscriptions) {
        (state.subscriptions.keys + state.items.mapNotNull { it.subId })
            .filter { it > 0 }.sortedBy(state::subscriptionName)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val scroll = rememberLazyListState()
        LaunchedEffect(state.activeView?.id, state.views) {
            scroll.scrollToItem(state.views.indexOfFirst { it.id == state.activeView?.id } + 1)
        }
        LazyRow(Modifier.weight(1f), state = scroll, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(selected = state.activeView == null, onClick = { vm.selectView(null) },
                    label = { Text("全部任务") })
            }
            items(state.views, key = { it.id }) { view ->
                FilterChip(selected = view.id == state.activeView?.id, onClick = { vm.selectView(view) },
                    label = { Text(view.name) })
            }
        }
        TextButton(onClick = { showCreate = true }) { Text("＋ 创建视图") }
    }
    state.viewError?.let { reason ->
        TextButton(onClick = vm::refresh, modifier = Modifier.padding(start = 8.dp)) {
            Text("视图加载失败：$reason。点击重试")
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("标签", labels, state.label, { it }) { vm.filter(it, state.subscription) }
        Choice("关联订阅", subscriptions, state.subscription, state::subscriptionName) {
            vm.filter(state.label, it)
        }
        if (state.label != null || state.subscription != null) {
            TextButton(onClick = { vm.filter(null, null) }) { Text("重置筛选") }
        }
    }
    if (showCreate) {
        var name by rememberSaveable { mutableStateOf("") }
        var keyword by rememberSaveable { mutableStateOf("") }
        var label by rememberSaveable { mutableStateOf(state.label) }
        var subscription by rememberSaveable { mutableStateOf(state.subscription) }
        var submitted by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(state.creating, state.createError, submitted) {
            if (submitted && !state.creating) {
                if (state.createError == null) showCreate = false
                submitted = false
            }
        }
        val dismiss = {
            if (!state.creating) {
                vm.closeCreate()
                showCreate = false
            }
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("创建视图") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("视图名称") }, singleLine = true)
                    OutlinedTextField(keyword, { keyword = it }, label = { Text("任务名称包含（可选）") }, singleLine = true)
                    Choice("标签包含", labels, label, { it }) { label = it }
                    Choice("关联订阅", subscriptions, subscription, state::subscriptionName) { subscription = it }
                    Text("同时满足以上条件的任务会出现在此视图中。", style = MaterialTheme.typography.bodySmall)
                    state.createError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !state.creating, onClick = {
                    submitted = true
                    vm.createView(name, keyword, label, subscription)
                }) { Text(if (state.creating) "创建中…" else "创建") }
            },
            dismissButton = { TextButton(onClick = dismiss, enabled = !state.creating) { Text("取消") } },
        )
    }
}

@Composable
private fun <T : Any> Choice(
    title: String, options: List<T>, selected: T?, display: (T) -> String, onSelect: (T?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = selected != null, onClick = { expanded = true },
            label = { Text((selected?.let(display) ?: title) + " ▾") })
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            DropdownMenuItem(text = { Text("不限$title") }, onClick = {
                onSelect(null)
                expanded = false
            })
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("暂无可选项") }, enabled = false, onClick = {})
            }
            options.forEach { value ->
                DropdownMenuItem(text = { Text(display(value)) }, onClick = {
                    onSelect(value)
                    expanded = false
                })
            }
        }
    }
}
