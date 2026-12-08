package fr.cedric.famille

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.ListType
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.ShopList
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.norm
import kotlinx.coroutines.flow.MutableStateFlow

/** Texte reçu par « Partager › Famille », en attente d'import. */
object SharedImport {
    val text = MutableStateFlow<String?>(null)
}

data class ImportedItem(val name: String, val qty: String, val category: String?)
data class ImportedList(val title: String, val items: List<ImportedItem>, val alreadyChecked: Int)

/**
 * Lecture d'une liste partagée en texte. Format FamilyWall :
 *   Magasin bio / ***** / FRUITS & LÉGUMES / ❏ Concombres / ... / ***** / Envoyé avec FamilyWall…
 * Marche aussi avec une simple liste (une ligne par article, « - » ou « • » devant).
 */
object TextListParser {
    private val UNCHECKED = listOf("❏", "☐", "□", "○", "◯", "- ", "• ", "* ", "[ ]")
    private val CHECKED = listOf("☑", "☒", "✓", "✔", "■", "●", "[x]", "[X]")
    private val QTY = Regex("^(.*?)\\s*[xX×]\\s?(\\d{1,3})$")

    fun parse(text: String): ImportedList {
        var title = ""
        var category: String? = null
        var checked = 0
        val items = mutableListOf<ImportedItem>()
        for (raw in text.replace("\r", "").split("\n")) {
            val l = raw.trim()
            if (l.isEmpty() || l.all { it == '*' || it == '-' || it == '=' || it == '_' }) continue
            if (l.startsWith("http") || l.contains("FamilyWall", ignoreCase = true) && l.contains("Envoy", ignoreCase = true)) continue
            if (CHECKED.any { l.startsWith(it) }) { checked++; continue }
            val prefix = UNCHECKED.firstOrNull { l.startsWith(it) }
            if (prefix != null) {
                val n = l.removePrefix(prefix).trim()
                if (n.isNotEmpty()) items += item(n, category)
                continue
            }
            val letters = l.filter { it.isLetter() }
            when {
                title.isEmpty() && items.isEmpty() && category == null -> title = l
                letters.isNotEmpty() && letters == letters.uppercase() -> category = l
                else -> items += item(l, category) // ligne simple : un article
            }
        }
        return ImportedList(title, items, checked)
    }

    private fun item(n: String, cat: String?): ImportedItem {
        val m = QTY.find(n)
        return if (m != null && m.groupValues[1].isNotBlank()) ImportedItem(m.groupValues[1].trim(), m.groupValues[2], cat)
        else ImportedItem(n, "", cat)
    }

    /** « FRUITS & LÉGUMES » -> « Fruits et légumes » si la liste a ce rayon. */
    fun rayonFor(list: ShopList, category: String?): String? {
        if (category == null) return null
        val c = norm(category).replace("&", "et").replace(Regex("\\s+"), " ")
        if (c.startsWith("non class") || c == "divers" || c == "autres") return null
        list.rayons.firstOrNull { norm(it) == c }?.let { return it }
        val first = c.split(" ").first().trimEnd('s')
        return list.rayons.firstOrNull { norm(it).split(" ").first().trimEnd('s') == first }
    }

    /** Liste correspondant au titre (« Magasin bio » -> Bio, « Leclerc » -> Supermarché…). */
    fun guessList(d: AppData, title: String): ShopList? {
        val t = norm(title)
        if (t.isBlank()) return null
        return d.visibleLists.firstOrNull { norm(it.name) == t }
            ?: d.visibleLists.firstOrNull { t.contains(norm(it.name)) || norm(it.name).contains(t) }
            ?: d.visibleLists.firstOrNull { l -> l.stores.any { t.contains(norm(it)) } }
            ?: d.visibleLists.firstOrNull { l ->
                (l.type == ListType.BIO && t.contains("bio")) || (l.type == ListType.PICARD && t.contains("picard")) ||
                    (l.type == ListType.SUPER && (t.contains("super") || t.contains("hyper") || t.contains("courses"))) ||
                    (l.isTodo && (t.contains("faire") || t.contains("tache")))
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportTextDialog(text: String, onDone: (String?) -> Unit) {
    val ctx = LocalContext.current
    val d = Store.data.value
    val parsed = remember(text) { TextListParser.parse(text) }
    var listId by remember { mutableStateOf(TextListParser.guessList(d, parsed.title)?.id ?: "") }
    var store by remember { mutableStateOf<String?>(null) }
    val keep = remember(text) { mutableStateListOf<Boolean>().apply { repeat(parsed.items.size) { add(true) } } }
    val list = d.list(listId)

    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(if (parsed.title.isNotBlank()) "Importer « ${parsed.title} »" else "Importer une liste") },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Text("Dans la liste", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        d.visibleLists.forEach { l -> FilterChip(listId == l.id, { listId = l.id; store = null }, label = { Text(l.name) }) }
                    }
                    if (list != null && list.hasSubStores) {
                        Text("Magasin", fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(store == null, { store = null }, label = { Text("Tous") })
                            list.stores.forEach { st -> FilterChip(store == st, { store = st }, label = { Text(st) }) }
                        }
                    }
                    if (parsed.items.isEmpty()) Text("Aucun article trouvé dans le texte reçu.", color = MaterialTheme.colorScheme.error)
                    if (parsed.alreadyChecked > 0) Text("${parsed.alreadyChecked} article(s) déjà coché(s) ignoré(s).", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                itemsIndexed(parsed.items) { i, it ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep.getOrElse(i) { true }, { v -> keep[i] = v })
                        Column {
                            Text(it.name + if (it.qty.isNotBlank()) " · x${it.qty}" else "")
                            // rayons de FamilyWall ignorés : l'article va dans le rayon habituel de ta liste
                            val r = list?.let { l -> if (l.isTodo) null else Ops.guessRayon(d, l, it.name) }
                            if (r != null) Text(r, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            val n = keep.count { it }
            Button(enabled = list != null && n > 0, onClick = {
                val l = list ?: return@Button
                parsed.items.forEachIndexed { i, it ->
                    if (keep.getOrElse(i) { true }) Ops.addItem(l.id, it.name, it.qty, listOfNotNull(store))
                }
                Toast.makeText(ctx, "$n article${if (n > 1) "s" else ""} ajouté${if (n > 1) "s" else ""} dans ${l.name}", Toast.LENGTH_SHORT).show()
                onDone(l.id)
            }) { Text("Ajouter $n article${if (n > 1) "s" else ""}") }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Annuler") } },
    )
}
