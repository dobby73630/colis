package fr.cedric.famille

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Hist
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.norm
import java.util.Locale

/**
 * « Mes produits » : tout ce que l'appli a appris (achats, produits ajoutés à
 * la main) et qui sert aux suggestions. Partagé entre les deux téléphones.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductsScreen(onBack: () -> Unit) {
    val d by Store.data.collectAsState()
    var listId by remember { mutableStateOf(d.visibleLists.firstOrNull { !it.isTodo }?.id ?: "") }
    var q by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Hist?>(null) }
    var adding by remember { mutableStateOf(false) }
    val prods = d.products.filter { it.listId == listId && (q.isBlank() || norm(it.name).contains(norm(q))) }
        .sortedBy { norm(it.name) }

    Scaffold(
        topBar = {
            Row(Modifier.statusBarsPadding().padding(4.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
                Text("Mes produits", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            }
        },
        floatingActionButton = { FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Default.Add, "Nouveau produit") } },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
            item {
                Text(
                    "Produits appris de vos listes ou ajoutés ici : ils sont proposés pendant la saisie, avec leur rayon et leur dernier prix.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    d.visibleLists.filter { !it.isTodo }.forEach { l ->
                        FilterChip(listId == l.id, { listId = l.id }, label = { Text(l.name + " (" + d.products.count { it.listId == l.id } + ")") })
                    }
                }
                OutlinedTextField(q, { q = it }, placeholder = { Text("Rechercher") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (prods.isEmpty()) item {
                Text("Aucun produit appris pour cette liste.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp))
            }
            items(prods, key = { it.key }) { h ->
                var askDelete by remember { mutableStateOf(false) }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (h.thumb.isNotBlank()) { PhotoThumb(h.thumb, 44); androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 10.dp)) }
                Column(Modifier.weight(1f).clickable { editing = h }.padding(vertical = 10.dp)) {
                    Row {
                        Text(short(h.name), fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
                        if (h.hasPrice) Text(String.format(Locale.FRENCH, "%.2f €", h.price), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        listOfNotNull(
                            h.rayon.ifBlank { null },
                            h.nutri.takeIf { it.isNotBlank() }?.let { "Nutri-Score $it" },
                            if (h.barcode.isNotBlank()) "scanné" else null,
                            if (h.count > 0) "acheté ${h.count} fois" else null,
                            if (h.storePrices.isNotEmpty()) h.storePrices.entries.joinToString(" · ") { (k, v) -> String.format(Locale.FRENCH, "%s %.2f €", k, v) } else null,
                        ).joinToString(" · "),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // suppression directe, sans ouvrir la fiche
                IconButton(onClick = { askDelete = true }) { Icon(androidx.compose.material.icons.Icons.Default.Delete, "Supprimer") }
                }
                if (askDelete) AlertDialog(
                    onDismissRequest = { askDelete = false },
                    title = { Text("Supprimer « ${short(h.name)} » ?") },
                    confirmButton = { TextButton(onClick = { Ops.deleteProduct(h); askDelete = false }) {
                        Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
                    dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Annuler") } },
                )
                HorizontalDivider()
            }
        }
    }
    if (adding) ProductDialog(null, listId, onDismiss = { adding = false })
    editing?.let { h -> ProductDialog(h, h.listId, onDismiss = { editing = null }) }
}

@Composable
fun ProductDialog(h: Hist?, listId: String, onDismiss: () -> Unit, initialName: String = "", onSaved: (String) -> Unit = {}) {
    val d = Store.data.value
    val list = d.list(listId)
    var name by remember { mutableStateOf(h?.name ?: initialName) }
    var rayon by remember { mutableStateOf(h?.rayon ?: "") }
    var price by remember { mutableStateOf(h?.takeIf { it.hasPrice }?.let { formatPrice(it.price) } ?: "") }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (h == null) "Nouveau produit" else "Produit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (list != null && list.rayons.isNotEmpty()) Box {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Rayon : " + rayon.ifBlank { "automatique" }, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        list.rayons.forEach { r -> DropdownMenuItem(text = { Text(r) }, onClick = { rayon = r; menu = false }) }
                    }
                }
                OutlinedTextField(
                    price, { price = it }, label = { Text("Prix habituel (€)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                )
                if (h != null && h.aliases.isNotEmpty()) Text(
                    "Reconnu sur les tickets : " + h.aliases.joinToString(", "),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (h != null) TextButton(onClick = { confirmDelete = true }) {
                    Text("Supprimer ce produit", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && list != null, onClick = {
                val r = rayon.ifBlank { Ops.guessRayon(d, list!!, name) }
                Ops.saveProduct(h, listId, name.trim(), r, parsePrice(price))
                onSaved(name.trim())
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    if (confirmDelete && h != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « ${short(h.name)} » ?") },
        text = { Text("Il ne sera plus proposé (sur les deux téléphones). Les articles déjà dans les listes ne bougent pas.") },
        confirmButton = { TextButton(onClick = { Ops.deleteProduct(h); confirmDelete = false; onDismiss() }) {
            Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}
