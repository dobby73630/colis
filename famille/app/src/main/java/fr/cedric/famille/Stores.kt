package fr.cedric.famille

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Place
import fr.cedric.famille.core.ShopList
import fr.cedric.famille.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Magasins d'une liste : chaque enseigne est soit « la plus proche de ma
 * position », soit épinglée sur un magasin précis (adresse).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoresDialog(list: ShopList, onDismiss: () -> Unit) {
    val stores = remember { mutableStateListOf<String>().apply { addAll(list.stores) } }
    val places = remember { mutableStateListOf<Place>().apply { addAll(list.places) } }
    var formats by remember { mutableStateOf(list.formats) }
    var newStore by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Magasins et adresses") },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text(
                        "Sans adresse choisie, l'appli prend le magasin de l'enseigne le plus proche de toi. " +
                            (if (stores.size >= 2) "Chaque enseigne a sa sous-liste dans « ${list.name} ». " else "") +
                            "Pour une sous-liste dédiée à un format, ajoute par exemple « Leclerc Drive » ou « Carrefour City ».",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(stores.toList(), key = { it }) { st ->
                    val pin = places.firstOrNull { it.brand == st }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(st, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (pin != null) pin.name + (if (pin.address.isNotBlank()) " — " + pin.address else "") else "Le plus proche de ma position",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { stores.remove(st); places.removeAll { it.brand == st } }) {
                                Icon(Icons.Default.Close, "Retirer $st")
                            }
                        }
                        if (pin == null && Distances.splitStore(st).second == null) {
                            val sel = formats[st].orEmpty()
                            Text("Formats pris en compte", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilterChip(sel.isEmpty(), { formats = formats - st }, label = { Text("Tous sauf drive") })
                                Distances.FORMATS.forEach { f ->
                                    FilterChip(f in sel, {
                                        val n = if (f in sel) sel - f else sel + f
                                        formats = if (n.isEmpty()) formats - st else formats + (st to n)
                                    }, label = { Text(if (f == "Principal") "Hyper / Super" else f) })
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { picking = st }) {
                                Icon(Icons.Default.LocationOn, null)
                                Text(if (pin != null) " Changer" else " Choisir mon magasin")
                            }
                            if (pin != null) TextButton(onClick = { places.removeAll { it.brand == st } }) { Text("Le plus proche") }
                        }
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newStore, { newStore = it }, placeholder = { Text("Ajouter une enseigne") }, singleLine = true, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            val n = newStore.trim()
                            if (n.isNotBlank() && n !in stores) stores.add(n)
                            newStore = ""
                        }) { Icon(Icons.Default.Add, "Ajouter") }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                Ops.saveList(list.copy(stores = stores.toList(), places = places.filter { it.brand in stores },
                    formats = formats.filterKeys { it in stores }))
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )

    picking?.let { brand ->
        PlacePicker(brand, onDismiss = { picking = null }, onPick = { p ->
            places.removeAll { it.brand == brand }
            places.add(p)
            picking = null
        })
    }
}

/** Recherche d'un magasin précis autour de soi (ou dans une ville). */
@Composable
private fun PlacePicker(brand: String, onDismiss: () -> Unit, onPick: (Place) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(brand) }
    var results by remember { mutableStateOf<List<Found>>(emptyList()) }
    var msg by remember { mutableStateOf("Recherche…") }

    fun run() {
        msg = "Recherche…"
        scope.launch {
            try {
                val loc = Distances.location(ctx)
                val r = withContext(Dispatchers.IO) { Distances.search(query, loc) }
                results = r
                msg = if (r.isEmpty()) "Aucun résultat. Essaie « $brand Chambéry », ou une adresse (rue, ville)." else ""
            } catch (e: Exception) {
                msg = "Recherche impossible : ${e.message}"
            }
        }
    }
    LaunchedEffect(Unit) { run() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mon magasin $brand") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f),
                        label = { Text("Enseigne, ville ou adresse") })
                    IconButton(onClick = { run() }) { Icon(Icons.Default.Search, "Rechercher") }
                }
                if (msg.isNotBlank()) Text(msg, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {
                    scope.launch {
                        val loc = Distances.location(ctx)
                        if (loc == null) msg = "Position introuvable : active la localisation."
                        else onPick(Place(brand, "$brand (ma position)", "", loc.latitude, loc.longitude))
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.LocationOn, null)
                    Text(" Je suis dans ce magasin : utiliser ma position")
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(results) { f ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                onPick(Place(brand, f.name, f.address, f.lat, f.lon, f.hours))
                            }.padding(vertical = 8.dp),
                        ) {
                            Row {
                                Text(f.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (f.km > 0) Text(String.format(Locale.FRENCH, "%.1f km", f.km), fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (f.address.isNotBlank()) Text(f.address, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
