package fr.cedric.famille

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Item
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.periodLabel
import fr.cedric.famille.core.today
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PERIODS = listOf(1 to "Tous les jours", 3 to "3 jours", 5 to "5 jours", 7 to "Semaine", 14 to "2 sem.", 21 to "3 sem.", 28 to "4 sem.")

/** Choix de la période : raccourcis + réglage au jour près. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeriodPicker(days: Int, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PERIODS.forEach { (d, l) -> FilterChip(days == d, { onChange(d) }, label = { Text(l) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(periodLabel(days).replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            FilledTonalIconButton(onClick = { if (days > 1) onChange(days - 1) }) { Text("−", fontSize = 18.sp) }
            Text("$days j", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp))
            FilledTonalIconButton(onClick = { if (days < 365) onChange(days + 1) }) { Text("+", fontSize = 18.sp) }
        }
    }
}

/**
 * Liste « Achats récurrents » : tous les articles récurrents, quelle que soit
 * leur liste. Un article mis en récurrent depuis une liste y apparaît aussi.
 */
@Composable
fun RecurringScreen(onBack: () -> Unit) {
    val d by Store.data.collectAsState()
    var editing by remember { mutableStateOf<Item?>(null) }
    var adding by remember { mutableStateOf(false) }
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
    val rec = d.items.filter { !it.deleted && it.recurDays > 0 && d.list(it.listId) != null }
        .sortedWith(compareBy({ d.list(it.listId)?.position ?: 0 }, { it.name }))

    Scaffold(
        topBar = {
            Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
                Text("Achats récurrents", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Default.Add, "Nouvel achat récurrent") }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "Chaque article revient non coché dans sa liste à chaque échéance, comptée depuis son inscription. " +
                        "Un article mis en récurrent depuis une liste apparaît aussi ici.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (rec.isEmpty()) item {
                Text("Aucun achat récurrent pour l'instant.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp))
            }
            items(rec, key = { it.id }) { it ->
                val l = d.list(it.listId)!!
                val due = LocalDate.ofEpochDay(it.nextDue())
                val onList = it.isActive() && !it.checked
                Card(
                    Modifier.fillMaxWidth().clickable { editing = it }, shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Refresh, null, tint = listColor(l))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(it.name + if (it.qty.isNotBlank()) " · ${it.qty}" else "", fontWeight = FontWeight.SemiBold)
                            Text(
                                l.name + (if (it.stores.isNotEmpty()) " › " + it.stores.joinToString(", ") else "") + " · " + periodLabel(it.recurDays),
                                fontSize = 12.sp, color = listColor(l),
                            )
                            Text(
                                (if (onList) "Sur la liste en ce moment · " else "") + "prochain retour " + due.format(fmt),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (adding) RecurringSheet(null, onDismiss = { adding = false })
    editing?.let { e -> RecurringSheet(d.items.firstOrNull { it.id == e.id } ?: e, onDismiss = { editing = null }) }
}

/** Création ou modification d'un achat récurrent. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RecurringSheet(item: Item?, onDismiss: () -> Unit) {
    val d = Store.data.value
    val lists = d.visibleLists.filter { !it.isTodo } + d.visibleLists.filter { it.isTodo }
    var name by remember { mutableStateOf(item?.name ?: "") }
    var listId by remember { mutableStateOf(item?.listId ?: lists.firstOrNull()?.id ?: "") }
    var stores by remember { mutableStateOf(item?.stores?.toSet() ?: emptySet()) }
    var days by remember { mutableStateOf(item?.recurDays?.takeIf { it > 0 } ?: 7) }
    var qty by remember { mutableStateOf(item?.qty ?: "") }
    var now by remember { mutableStateOf(true) }
    var confirmDelete by remember { mutableStateOf(false) }
    val list = d.list(listId)
    val sugg = if (list != null && item == null) Ops.suggestions(d, list, name, 6) else emptyList()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (item == null) "Nouvel achat récurrent" else "Achat récurrent", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(name, { name = it }, label = { Text("Article") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (sugg.isNotEmpty() && name.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sugg.forEach { s -> SuggestionChip(onClick = { name = s }, label = { Text(s) }) }
            }
            Text("Dans la liste", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                lists.forEach { l ->
                    FilterChip(listId == l.id, { if (item == null) { listId = l.id; stores = emptySet() } }, label = { Text(l.name) },
                        enabled = item == null || listId == l.id)
                }
            }
            if (list != null && list.hasSubStores) {
                Text("Magasin", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(stores.isEmpty(), { stores = emptySet() }, label = { Text("Tous") })
                    list.stores.forEach { st ->
                        FilterChip(st in stores, {
                            stores = if (st in stores) stores - st else stores + st
                            if (stores.size == list.stores.size) stores = emptySet()
                        }, label = { Text(st) })
                    }
                }
            }
            Text("Revient", fontWeight = FontWeight.SemiBold)
            PeriodPicker(days) { days = it }
            OutlinedTextField(qty, { qty = it }, label = { Text("Quantité (facultatif)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (item == null) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("À acheter dès maintenant")
                    Text(
                        if (now) "Ajouté tout de suite à la liste" else "Apparaîtra le " +
                            LocalDate.ofEpochDay(today() + days).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(now, { now = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item != null) OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                    Text("Supprimer", color = MaterialTheme.colorScheme.error)
                }
                Button(enabled = name.isNotBlank() && list != null, modifier = Modifier.weight(2f), onClick = {
                    if (item == null) {
                        Ops.addRecurring(listId, name, days, list!!.stores.filter { it in stores }, now, qty.trim())
                    } else {
                        Ops.saveItem(item.copy(name = name.trim(), recurDays = days, qty = qty.trim(),
                            stores = list!!.stores.filter { it in stores }))
                    }
                    onDismiss()
                }) { Text("Enregistrer") }
            }
        }
    }
    if (confirmDelete && item != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « ${short(item.name)} » des achats récurrents ?") },
        text = { Text("S'il est sur la liste en ce moment, il y reste, mais ne reviendra plus.") },
        confirmButton = { TextButton(onClick = { Ops.stopRecurring(item.id); confirmDelete = false; onDismiss() }) {
            Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}
