package fr.cedric.famille

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Catalog
import fr.cedric.famille.core.ListType
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.ShopList
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.SyncState
import fr.cedric.famille.core.occurrences
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale


@Composable
fun SyncLine() {
    val st by Store.syncState.collectAsState()
    val msg by Store.syncMessage.collectAsState()
    val (txt, col) = when (st) {
        SyncState.OFF -> "Dropbox non connecté — voir Réglages" to MaterialTheme.colorScheme.error
        SyncState.SYNCING -> "Synchronisation…" to MaterialTheme.colorScheme.onSurfaceVariant
        SyncState.ERROR -> (if (msg.contains("Session Dropbox")) "Dropbox : $msg"
            else "Hors réseau · tout est enregistré, envoi automatique au retour du réseau") to MaterialTheme.colorScheme.error
        SyncState.IDLE -> "Synchronisé avec Dropbox" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (st == SyncState.IDLE) Icons.Default.CheckCircle else if (st == SyncState.SYNCING) Icons.Default.Refresh else Icons.Default.Warning,
            null, tint = if (st == SyncState.IDLE) MaterialTheme.colorScheme.primary else col, modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(txt, fontSize = 12.sp, color = col, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
    }
}

@Composable
fun Avatar(id: String, name: String, size: Int = 32) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(memberColor(id)),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.background, fontWeight = FontWeight.Bold, fontSize = (size * 0.42).sp)
    }
}

@Composable
fun HomeScreen(modifier: Modifier, onOpen: (String) -> Unit, onSettings: () -> Unit, onRecurring: () -> Unit,
               onBudget: () -> Unit = {}, onMeals: () -> Unit = {}) {
    val d by Store.data.collectAsState()
    val dist by Distances.results.collectAsState()
    val distStatus by Distances.status.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<ShopList?>(null) }
    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { Distances.refresh(ctx, Store.data.value.visibleLists, force = true) }
    }
    LaunchedEffect(d.visibleLists.map { it.stores to it.places }) {
        if (Distances.hasPermission(ctx)) Distances.refresh(ctx, d.visibleLists)
    }
    var names by remember { mutableStateOf(false) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mes listes", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    SyncLine()
                }
                IconButton(onClick = { names = true }) { Icon(Icons.Default.Person, "Prénoms") }
                IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Réglages") }
            }
        }
        if (!Distances.hasPermission(ctx)) item {
            OutlinedButton(onClick = {
                locPerm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }, modifier = Modifier.fillMaxWidth()) { Text("Afficher la distance des magasins") }
        } else if (distStatus.isNotBlank()) item {
            Text(distStatus, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(d.visibleLists, key = { it.id }) { l ->
            val its = d.itemsOf(l.id)
            val todo = its.count { !it.checked }
            val c = listColor(l)
            Card(
                Modifier.fillMaxWidth().clickable { onOpen(l.id) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(if (l.isTodo) Icons.Default.CheckCircle else Icons.Default.ShoppingCart, null, tint = c)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(l.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Text(
                                if (l.isTodo) "$todo tâche" + (if (todo > 1) "s" else "") else "$todo à acheter",
                                color = c, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                            )
                        }
                        val near = dist[l.id]?.firstOrNull()
                        val sub = when {
                            near != null -> near.label
                            l.isTodo -> "Liste sans magasin"
                            l.stores.isNotEmpty() -> l.stores.joinToString(", ")
                            else -> Catalog.TYPE_LABELS[l.type] ?: ""
                        }
                        Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item {
            val nRec = d.items.count { !it.deleted && it.recurDays > 0 && d.list(it.listId) != null }
            Card(
                Modifier.fillMaxWidth().clickable { onRecurring() },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Refresh, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Achats récurrents", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text("$nRec article${if (nRec > 1) "s" else ""} qui reviennent tout seuls dans leurs listes",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        }
        item {
            val spent = fr.cedric.famille.core.Ops.spending(d, java.time.YearMonth.now()).sumOf { it.second }
            val nMeals = d.menu.count { !it.deleted && it.day >= fr.cedric.famille.core.today() && it.day < fr.cedric.famille.core.today() + 7 }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(Modifier.weight(1f).clickable { onBudget() }, shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Dépenses", fontWeight = FontWeight.SemiBold)
                        Text(fr.cedric.famille.core.euros(spent) + " ce mois" +
                            (if (d.shared.budget > 0) " / " + fr.cedric.famille.core.euros(d.shared.budget) else ""),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Card(Modifier.weight(1f).clickable { onMeals() }, shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Repas", fontWeight = FontWeight.SemiBold)
                        Text(if (nMeals > 0) "$nMeals prévu${if (nMeals > 1) "s" else ""} cette semaine" else "Prévoir la semaine",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            OutlinedButton(
                onClick = { editing = ShopList(name = "", type = ListType.AUTRE) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("Nouvelle liste (magasin ou choses à faire)")
            }
        }
        item { UpcomingEvents(d) }
    }

    editing?.let { l -> ListEditDialog(l, isNew = true, onDismiss = { editing = null }) }
    if (names) NamesDialog(onDismiss = { names = false })
}

/** Prénoms des deux utilisateurs et propriétaire de ce téléphone. */
@Composable
fun NamesDialog(onDismiss: () -> Unit) {
    val d = Store.data.value
    var n1 by remember { mutableStateOf(d.memberName("u1")) }
    var n2 by remember { mutableStateOf(d.memberName("u2")) }
    var me by remember { mutableStateOf(Store.me.ifBlank { "u1" }) }
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Prénoms") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(n1, { n1 = it }, label = { Text("Personne 1") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(n2, { n2 = it }, label = { Text("Personne 2") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Ce téléphone est celui de :", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(me == "u1", { me = "u1" }, label = { Text(n1.ifBlank { "Personne 1" }) })
                    FilterChip(me == "u2", { me = "u2" }, label = { Text(n2.ifBlank { "Personne 2" }) })
                }
            }
        },
        confirmButton = {
            Button(enabled = n1.isNotBlank() && n2.isNotBlank(), onClick = {
                if (n1.trim() != d.memberName("u1")) Ops.renameMember("u1", n1)
                if (n2.trim() != d.memberName("u2")) Ops.renameMember("u2", n2)
                Store.me = me
                Reminders.reschedule(ctx, Store.data.value)
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun UpcomingEvents(d: AppData) {
    val now = LocalDateTime.now()
    val occ = occurrences(d.events, now.minusHours(1), now.plusDays(14)).take(3)
    val today = now.toLocalDate()
    val holidays = (fr.cedric.famille.core.joursFeries(today.year) + fr.cedric.famille.core.joursFeries(today.year + 1))
        .filter { !it.key.isBefore(today) && it.key.isBefore(today.plusDays(15)) }
    if (occ.isEmpty() && holidays.isEmpty()) return
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(6.dp))
        Text("Prochains rendez-vous", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        holidays.forEach { (day, name) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🇫🇷", fontSize = 16.sp)
                Spacer(Modifier.width(10.dp))
                Text("$name (férié)", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                Text(if (day == today) "aujourd'hui" else day.format(fmt), fontSize = 12.sp, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        occ.forEach { o ->
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.event.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            o.start.format(fmt) + if (o.event.allDay) "" else " · " + o.start.format(DateTimeFormatter.ofPattern("HH:mm")),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Avatar(o.event.assignee, d.memberName(o.event.assignee), 28)
                }
            }
        }
    }
}

/** Création ou modification d'une liste : nom, type, enseignes, couleur. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListEditDialog(list: ShopList, isNew: Boolean, onDismiss: () -> Unit, onDeleted: () -> Unit = {}) {
    var name by remember { mutableStateOf(list.name) }
    var type by remember { mutableStateOf(list.type) }
    var stores by remember { mutableStateOf(list.stores.joinToString(", ")) }
    var color by remember { mutableStateOf(if (isNew) defaultColor(list.type) else list.color) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nouvelle liste" else "Modifier la liste") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (isNew) {
                    Text("Type", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Catalog.TYPE_LABELS.forEach { (k, v) ->
                            FilterChip(selected = type == k, onClick = { type = k; color = defaultColor(k) }, label = { Text(v) })
                        }
                    }
                }
                if (type != ListType.TODO) {
                    OutlinedTextField(
                        stores, { stores = it }, label = { Text("Enseignes (pour la distance)") },
                        placeholder = { Text("ex. Biocoop, Satoriz") }, modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Couleur", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LIST_COLORS.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(36.dp).clip(CircleShape)
                                .background(if (isDark()) c.second else c.first)
                                .clickable { color = i },
                            contentAlignment = Alignment.Center,
                        ) { if (i == color) Icon(Icons.Default.CheckCircle, null, tint = Color.White) }
                    }
                }
                if (!isNew) TextButton(onClick = { confirmDelete = true }) {
                    Text("Supprimer cette liste", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = {
                val s = stores.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                Ops.saveList(
                    list.copy(
                        name = name.trim(), type = type, color = color,
                        stores = if (type == ListType.TODO) emptyList() else s,
                        rayons = if (isNew) Catalog.defaultRayons(type) else list.rayons,
                    )
                )
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « ${short(list.name)} » ?") },
        text = { Text("La liste et tous ses articles seront supprimés sur les deux téléphones.") },
        confirmButton = {
            TextButton(onClick = { Ops.deleteList(list.id); confirmDelete = false; onDismiss(); onDeleted() }) {
                Text("Supprimer", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}

/** Premier lancement : qui utilise ce téléphone ? */
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val d by Store.data.collectAsState()
    var n1 by remember { mutableStateOf(d.members.first { it.id == "u1" }.name) }
    var n2 by remember { mutableStateOf(d.members.first { it.id == "u2" }.name) }
    var me by remember { mutableStateOf("u1") }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Bienvenue", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Vos prénoms servent à attribuer les rendez-vous.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(n1, { n1 = it }, label = { Text("Personne 1") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(n2, { n2 = it }, label = { Text("Personne 2") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Qui utilise ce téléphone ?", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = me == "u1", onClick = { me = "u1" }, label = { Text(n1.ifBlank { "Personne 1" }) })
            FilterChip(selected = me == "u2", onClick = { me = "u2" }, label = { Text(n2.ifBlank { "Personne 2" }) })
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = {
            if (n1 != d.members.first { it.id == "u1" }.name) Ops.renameMember("u1", n1)
            if (n2 != d.members.first { it.id == "u2" }.name) Ops.renameMember("u2", n2)
            Store.me = me
            onDone()
        }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Commencer") }
        Text(
            "Ensuite : Réglages › Dropbox pour partager les listes avec l'autre téléphone.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
