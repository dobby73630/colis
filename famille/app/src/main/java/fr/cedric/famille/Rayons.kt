package fr.cedric.famille

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.norm

/**
 * Ordre des rayons (par liste, ou propre à un magasin) et ordre des produits
 * dans chaque rayon, pour faire les courses dans l'ordre du parcours.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RayonsScreen(initialList: String?, initialStore: String?, onBack: () -> Unit) {
    val d by Store.data.collectAsState()
    val shopLists = d.visibleLists.filter { !it.isTodo }
    var listId by remember { mutableStateOf(initialList ?: shopLists.firstOrNull()?.id ?: "") }
    var store by remember { mutableStateOf(initialStore) }
    var open by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var newRayon by remember { mutableStateOf("") }
    val list = d.list(listId)
    val own = list != null && store != null && list.storeRayons[store].orEmpty().isNotEmpty()
    val rayons = list?.rayonsFor(store).orEmpty()

    fun save(rs: List<String>) {
        val l = list ?: return
        Ops.setRayonOrder(l.id, if (store != null && own) store else null, rs)
    }

    fun products(r: String): List<String> {
        val l = list ?: return emptyList()
        val names = (d.products.filter { it.listId == l.id && it.rayon == r }.map { it.name } +
            d.itemsOf(l.id).filter { it.rayon == r }.map { it.name })
            .distinctBy { norm(it) }
        return names.sortedWith(compareBy({ d.productOrder(l.id, it) }, { norm(it) }))
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
                Text("Ordre des rayons", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            }
            Text("Range les rayons dans l'ordre de ton parcours. Touche un rayon pour ranger ses produits.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                shopLists.forEach { l -> FilterChip(listId == l.id, { listId = l.id; store = null; open = null }, label = { Text(l.name) }) }
            }
            if (list != null && list.hasSubStores) {
                Text("Magasin", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(store == null, { store = null }, label = { Text("Ordre commun") })
                    list.stores.forEach { st -> FilterChip(store == st, { store = st }, label = { Text(st) }) }
                }
                val st = store
                if (st != null) {
                    if (!own) {
                        Text("$st utilise l'ordre commun de la liste.", fontSize = 13.sp)
                        OutlinedButton(onClick = { Ops.setRayonOrder(list.id, st, list.rayons) }) { Text("Ordre propre à $st") }
                    } else {
                        TextButton(onClick = { Ops.resetStoreRayons(list.id, st) }) { Text("Revenir à l'ordre commun pour $st") }
                    }
                }
            }
        }
        itemsIndexed(rayons, key = { _, r -> r }) { i, r ->
            val editable = store == null || own
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. $r", fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).clickable { open = if (open == r) null else r }.padding(vertical = 10.dp))
                        if (editable) {
                            IconButton(onClick = { if (i > 0) save(rayons.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) {
                                Icon(Icons.Default.KeyboardArrowUp, "Monter")
                            }
                            IconButton(onClick = { if (i < rayons.size - 1) save(rayons.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < rayons.size - 1) {
                                Icon(Icons.Default.KeyboardArrowDown, "Descendre")
                            }
                        }
                        if (store == null) IconButton(onClick = { renaming = r }) { Icon(Icons.Default.Edit, "Renommer") }
                    }
                    if (open == r) {
                        val ps = products(r)
                        if (ps.isEmpty()) Text("Aucun produit connu dans ce rayon.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
                        ps.forEachIndexed { j, p ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                                Text(p, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                IconButton(onClick = { Ops.setProductOrder(listId, r, ps.toMutableList().apply { add(j - 1, removeAt(j)) }) }, enabled = j > 0) {
                                    Icon(Icons.Default.KeyboardArrowUp, "Monter $p")
                                }
                                IconButton(onClick = { Ops.setProductOrder(listId, r, ps.toMutableList().apply { add(j + 1, removeAt(j)) }) }, enabled = j < ps.size - 1) {
                                    Icon(Icons.Default.KeyboardArrowDown, "Descendre $p")
                                }
                            }
                        }
                    }
                }
            }
        }
        if (store == null && list != null) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newRayon, { newRayon = it }, placeholder = { Text("Nouveau rayon") }, singleLine = true, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    val n = newRayon.trim()
                    if (n.isNotEmpty() && n !in list.rayons) save(list.rayons + n)
                    newRayon = ""
                }) { Icon(Icons.Default.Add, "Ajouter") }
            }
        }
    }

    renaming?.let { r ->
        var txt by remember(r) { mutableStateOf(r) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rayon « $r »") },
            text = { OutlinedTextField(txt, { txt = it }, singleLine = true, label = { Text("Nom") }) },
            confirmButton = {
                Button(enabled = txt.isNotBlank(), onClick = { Ops.renameRayon(listId, r, txt); renaming = null }) { Text("Renommer") }
            },
            dismissButton = {
                TextButton(onClick = { Ops.renameRayon(listId, r, ""); renaming = null }) {
                    Text("Supprimer le rayon", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}
