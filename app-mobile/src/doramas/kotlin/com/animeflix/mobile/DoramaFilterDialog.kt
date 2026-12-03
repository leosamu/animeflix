package com.animeflix.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.animeflix.data.DoramaFilter
import com.animeflix.data.DoramaFilterOption
import com.animeflix.data.DoramasCatalog
import com.animeflix.playback.tvRemoteFocus
import kotlinx.coroutines.CancellationException

@Composable
internal fun DoramaFilterDialog(
    selected: Map<DoramaFilter, DoramaFilterOption>,
    movies: Boolean,
    tv: Boolean,
    onDismiss: () -> Unit,
    onApply: (Map<DoramaFilter, DoramaFilterOption>) -> Unit
) {
    var draft by remember { mutableStateOf(selected) }
    var options by remember { mutableStateOf<Map<DoramaFilter, List<DoramaFilterOption>>?>(null) }
    var failure by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf<DoramaFilter?>(null) }
    var lastCategory by remember { mutableStateOf<DoramaFilter?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(retry) {
        failure = false
        try {
            options = DoramasCatalog.filters()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            failure = true
        }
    }
    val choices = options
    AlertDialog(
        onDismissRequest = { if (tv && active != null) active = null else onDismiss() },
        title = { Text(active?.label ?: "Filtros del catálogo") },
        text = {
            when {
                failure -> TextButton(onClick = { retry++ }) { Text("Reintentar filtros") }
                choices == null -> CircularProgressIndicator()
                else -> key(active) { Column(Modifier.verticalScroll(rememberScrollState())) {
                    DoramaFilter.entries.forEach { filter ->
                        if (tv && active != null && active != filter) return@forEach
                        var inlineExpanded by remember { mutableStateOf(false) }
                        val expanded = if (tv) active == filter else inlineExpanded
                        fun closeOptions() { if (tv) active = null else inlineExpanded = false }
                        val candidates = choices[filter].orEmpty()
                        val otherFilters = draft - filter
                        var verified by remember(candidates, otherFilters) { mutableStateOf(emptyList<DoramaFilterOption>()) }
                        var checked by remember(candidates, otherFilters) { mutableIntStateOf(0) }
                        var batches by remember(candidates, otherFilters) { mutableIntStateOf(1) }
                        var verifyRetry by remember(candidates, otherFilters) { mutableIntStateOf(0) }
                        var checkFailed by remember(candidates, otherFilters) { mutableStateOf(false) }
                        val limit = minOf(batches * 12, candidates.size)
                        LaunchedEffect(expanded, limit, otherFilters, verifyRetry) {
                            if (!expanded || !filter.verifyOptions || checked >= limit) return@LaunchedEffect
                            checkFailed = false
                            try {
                                verified = verified + DoramasCatalog.availableFilterOptions(
                                    filter, candidates.subList(checked, limit), otherFilters, movies)
                                checked = limit
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                checkFailed = true
                            }
                        }
                        Column {
                            if (!tv || active == null) OutlinedButton(onClick = {
                                if (tv) { lastCategory = filter; active = filter } else inlineExpanded = !inlineExpanded
                            },
                                enabled = choices[filter].orEmpty().isNotEmpty(),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                    .then(if (filter == (lastCategory ?: DoramaFilter.entries.firstOrNull { choices[it].orEmpty().isNotEmpty() })) Modifier.focusRequester(first) else Modifier)
                                    .tvRemoteFocus()) {
                                Text("${filter.label}: ${draft[filter]?.label ?: "Cualquiera"} ▾")
                            }
                            if (expanded) Column(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                                DropdownMenuItem(text = { Text("Cualquiera") }, onClick = {
                                    draft = draft - filter
                                    closeOptions()
                                }, modifier = Modifier.then(if (tv) Modifier.focusRequester(first) else Modifier).tvRemoteFocus())
                                val visible = if (filter.verifyOptions) verified else candidates
                                visible.forEach { option ->
                                    DropdownMenuItem(text = { Text(if (draft[filter] == option) "✓ ${option.label}" else option.label) }, onClick = {
                                        draft = draft + (filter to option)
                                        closeOptions()
                                    }, modifier = Modifier.tvRemoteFocus())
                                }
                                if (filter.verifyOptions) {
                                    when {
                                        checkFailed -> DropdownMenuItem(text = { Text("Reintentar opciones") }, onClick = {
                                            verifyRetry++
                                        }, modifier = Modifier.tvRemoteFocus())
                                        checked < limit -> DropdownMenuItem(text = { Text("Comprobando opciones…") },
                                            enabled = false, onClick = {})
                                        checked < candidates.size -> DropdownMenuItem(text = { Text("Comprobar más opciones") },
                                            onClick = { batches++ }, modifier = Modifier.tvRemoteFocus())
                                        verified.isEmpty() -> DropdownMenuItem(text = { Text("Sin opciones con resultados") },
                                            enabled = false, onClick = {})
                                    }
                                }
                            }
                        }
                    }
                } }
            }
            LaunchedEffect(choices, active) {
                if (tv && choices?.values?.any { it.isNotEmpty() } == true) {
                    withFrameNanos { }
                    first.requestFocus()
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { draft = emptyMap(); onApply(draft) }, enabled = selected.isNotEmpty() || draft.isNotEmpty(),
                modifier = Modifier.tvRemoteFocus()) { Text("Limpiar") }
        },
        confirmButton = { TextButton(onClick = { onApply(draft) }, modifier = Modifier.tvRemoteFocus()) { Text("Aplicar") } }
    )
}
