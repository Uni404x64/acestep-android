package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.Byob
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import io.github.uni404x64.synthkit404.ui.theme.SectionStyle

private sealed interface TagDialog {
    data class AddTag(val category: String) : TagDialog
    data object AddCategory : TagDialog
    data class Actions(val category: String, val tag: String) : TagDialog
}

/**
 * Tags pop-up: foldable categories (fold state persists), search, tap to
 * toggle, long-press for favorite or remove, + to add a tag or a category.
 * Active tags are prepended to the description on Generate.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsSheet(onDone: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val ui by app.ui.state.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<TagDialog?>(null) }

    fun toggle(tag: String) = app.workspace.update {
        it.copy(activeTags = if (tag in it.activeTags) it.activeTags - tag else it.activeTags + tag)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${ws.activeTags.size} active", color = p.accent, fontFamily = Mono, modifier = Modifier.weight(1f))
            TextButton(onClick = { app.workspace.update { it.copy(activeTags = emptyList()) } }) {
                Text("Clear All", color = p.red)
            }
            GhostButton("Done", onClick = onDone, filled = true)
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Filter tags") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
        )
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ws.tags.entries.toList(), key = { it.key }) { (cat, tags) ->
                val q = query.trim().lowercase()
                val shown = if (q.isEmpty()) tags else tags.filter { q in it.lowercase() }
                if (q.isNotEmpty() && shown.isEmpty()) return@items
                val collapsed = cat in ui.collapsedCategories && q.isEmpty()
                GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            app.ui.update {
                                it.copy(collapsedCategories =
                                    if (cat in it.collapsedCategories) it.collapsedCategories - cat else it.collapsedCategories + cat)
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (collapsed) "▸" else "▾", color = p.text2, modifier = Modifier.padding(end = 8.dp))
                        Text(cat.uppercase(), style = SectionStyle, color = p.accent, modifier = Modifier.weight(1f))
                        val activeHere = tags.count { it in ws.activeTags }
                        if (activeHere > 0) Text("$activeHere", color = p.accent, fontFamily = Mono,
                            modifier = Modifier.padding(end = 6.dp))
                        if (cat == Byob.AI_SUGGESTED && tags.any { it !in ws.favoriteTags }) {
                            TextButton(onClick = {
                                app.workspace.update {
                                    val kept = it.tags[cat].orEmpty().filter { t -> t in it.favoriteTags }
                                    it.copy(tags = LinkedHashMap(it.tags).apply { if (kept.isEmpty()) remove(cat) else put(cat, kept) })
                                }
                            }, modifier = Modifier.height(44.dp)) {
                                Text("Clear", color = p.red, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = { dialog = TagDialog.AddTag(cat) }, modifier = Modifier.size(44.dp)) {
                            Text("+", color = p.accent, fontSize = 20.sp)
                        }
                    }
                    if (!collapsed) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            shown.sortedByDescending { it in ws.favoriteTags }.forEach { tag ->
                                Pill(
                                    text = tag,
                                    selected = tag in ws.activeTags,
                                    onClick = { toggle(tag) },
                                    leading = if (tag in ws.favoriteTags) "★" else null,
                                    onLongClick = { dialog = TagDialog.Actions(cat, tag) },
                                )
                            }
                        }
                    }
                }
            }
            item {
                GhostButton("+ Add Category", onClick = { dialog = TagDialog.AddCategory }, modifier = Modifier.fillMaxWidth())
                DimText("Tap a tag to turn it on. Long-press to favorite or remove it.", Modifier.padding(top = 8.dp))
            }
        }
    }

    when (val d = dialog) {
        is TagDialog.AddTag -> TextInputDialog("Add tag to ${d.category}", "e.g. lo-fi", onDismiss = { dialog = null }) { v ->
            val t = v.trim()
            if (t.isNotEmpty()) app.workspace.update {
                val list = it.tags[d.category].orEmpty()
                if (list.any { x -> x.equals(t, true) }) it
                else it.copy(tags = LinkedHashMap(it.tags).apply { put(d.category, list + t) })
            }
            dialog = null
        }
        TagDialog.AddCategory -> TextInputDialog("New category", "e.g. Era", onDismiss = { dialog = null }) { v ->
            val c = v.trim()
            if (c.isNotEmpty()) app.workspace.update {
                if (it.tags.containsKey(c)) it else it.copy(tags = LinkedHashMap(it.tags).apply { put(c, emptyList()) })
            }
            dialog = null
        }
        is TagDialog.Actions -> {
            val fav = d.tag in ws.favoriteTags
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(d.tag) },
                text = { Text("in ${d.category}") },
                confirmButton = {
                    TextButton(onClick = {
                        app.workspace.update {
                            it.copy(favoriteTags = if (fav) it.favoriteTags - d.tag else it.favoriteTags + d.tag)
                        }
                        dialog = null
                    }) { Text(if (fav) "☆ Unfavorite" else "⭐ Favorite", color = p.yellow) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        app.workspace.update {
                            it.copy(
                                tags = LinkedHashMap(it.tags).apply { put(d.category, it.tags[d.category].orEmpty() - d.tag) },
                                activeTags = it.activeTags - d.tag,
                                favoriteTags = it.favoriteTags - d.tag,
                            )
                        }
                        dialog = null
                    }) { Text("🗑 Remove tag", color = p.red) }
                },
            )
        }
        null -> {}
    }
}

@Composable
fun TextInputDialog(title: String, placeholder: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text(placeholder) }, colors = glassFieldColors(),
            )
        },
        confirmButton = { TextButton(onClick = { onOk(text) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
