package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.domain.Tracker
import io.github.chinmay28.countroster.core.domain.TrackerGroup

/** GroupsPage.tsx: named collections of trackers, which the home screen sections by. */
@Composable
fun GroupsScreen() {
    val env = LocalEnv.current
    val state by load(env) {
        val groups = core.groups.list()
        Triple(groups, groups.associate { it.id to core.groups.trackersIn(it.id) }, core.trackers.list(includeHidden = env.hiddenEnabled))
    }
    var name by remember { mutableStateOf("") }
    val (groups, members, trackers) = state?.getOrNull() ?: return Muted("Loading…", Modifier.padding(16.dp))

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("Groups")
        Muted("Group trackers to section the home screen — Morning, Health, Money.")
        WebCard {
            Field("New group", name, { name = it }, placeholder = "Name")
            WebButton("Create group", {
                val n = name.trim()
                env.act(onDone = { name = "" }) { core.groups.create(mapOf("name" to n)) }
            }, Modifier.padding(top = 8.dp), kind = BtnKind.PRIMARY, enabled = name.isNotBlank(), small = true)
        }
        if (groups.isEmpty()) Muted("No groups yet.")
        groups.forEachIndexed { i, g ->
            GroupCard(g, members[g.id].orEmpty(), trackers, i, groups)
        }
    }
}

@Composable
private fun GroupCard(g: TrackerGroup, members: List<Tracker>, trackers: List<Tracker>, index: Int, all: List<TrackerGroup>) {
    val env = LocalEnv.current
    var managing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    WebCard(topAccent = g.color?.let(::hexColor)) {
        Text(g.name, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = LocalTokens.current.text))
        if (members.isEmpty()) Muted("No trackers in this group.", size = 13)
        Column(Modifier.padding(vertical = 6.dp)) {
            members.forEachIndexed { j, m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(hexColor(m.color)))
                    Text(m.name, style = TextStyle(fontSize = 14.sp), modifier = Modifier.padding(start = 8.dp).weight(1f))
                    TextButton(onClick = {
                        val order = members.map { it.id }.toMutableList().apply { add(j - 1, removeAt(j)) }
                        env.act { core.groups.reorderMembers(g.id, order) }
                    }, enabled = j > 0) { Text("↑") }
                }
            }
        }
        Flow {
            WebButton("Trackers…", { managing = true }, small = true)
            WebButton("Rename", { renaming = true }, small = true)
            WebButton("↑", {
                val order = all.map { it.id }.toMutableList().apply { add(index - 1, removeAt(index)) }
                env.act { core.groups.reorder(order) }
            }, small = true, enabled = index > 0)
            WebButton("Delete", { confirmDelete = true }, small = true, kind = BtnKind.DANGER)
        }
    }
    if (managing) {
        AlertDialog(
            onDismissRequest = { managing = false },
            title = { Text(g.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val ids = members.map { it.id }.toSet()
                    for (t in trackers) {
                        CheckRow(t.name, t.id in ids) { on ->
                            env.act { if (on) core.groups.addTracker(g.id, t.id) else core.groups.removeTracker(g.id, t.id) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { managing = false }) { Text("Done") } },
        )
    }
    if (renaming) {
        var text by remember { mutableStateOf(g.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename group") },
            text = { Field("Name", text, { text = it }) },
            confirmButton = { TextButton(onClick = { env.act(onDone = { renaming = false }) { core.groups.update(g.id, mapOf("name" to text)) } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text("Delete the group \"${g.name}\"? Its trackers stay; only the grouping goes.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; env.act { core.groups.delete(g.id) } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
