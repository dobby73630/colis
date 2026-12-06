package fr.cedric.famille

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Catalog
import fr.cedric.famille.core.Hist
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.norm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Une ligne de ticket : libellé lu, prix unitaire, produit associé (null = ignorer). */
data class ReceiptLine(val label: String, val price: Double, val product: String?, val known: Boolean, val keep: Boolean)

object ReceiptParser {
    // prix en fin de ligne, éventuellement suivi de €, EUR et d'un code TVA (A, B, 1, 2, *…)
    private val PRICE = Regex("(-?\\d{1,4}\\s?[.,]\\s?\\d{2})\\s*(?:€|EUR|E)?\\s*[A-Z0-9*]{0,2}\\s*$")
    private val ONLY_PRICE = Regex("^\\s*-?\\d{1,4}\\s?[.,]\\s?\\d{2}\\s*(?:€|EUR|E)?\\s*[A-Z0-9*]{0,2}\\s*$")
    private val QTY = Regex("^(\\d{1,3})\\s*[xX*]\\s*(\\d{1,4}[.,]\\d{2})")
    private val SKIP = listOf(
        "total", "tva", "carte", "cb ", "c.b", "espece", "rendu", "monnaie", "a payer", "montant", "ticket",
        "avoir", "fidelite", "points", "ttc", "solde", "paiement", "credit", "debit", "articles", "article(s)",
        "net ", "remise", "reduction", "bon ", "caisse", "merci", "siret", "tel ", "date", "heure", "vendeur",
    )

    private fun num(s: String) = s.replace(" ", "").replace(",", ".").toDouble()

    /**
     * Ticket un peu penché : le libellé et le prix peuvent tomber sur deux
     * rangées différentes. Une rangée qui n'est qu'un prix est recollée au
     * libellé sans prix juste au-dessus.
     */
    private fun glue(rows: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (r in rows) {
            val prev = out.lastOrNull()
            if (prev != null && ONLY_PRICE.matches(r) && PRICE.find(prev) == null && prev.count { it.isLetter() } >= 3) {
                out[out.size - 1] = "$prev ${r.trim()}"
            } else out += r
        }
        return out
    }

    /** Lignes de texte (déjà regroupées par rangée) -> articles avec prix. */
    fun parse(rowsIn: List<String>): List<Pair<String, Double>> {
        val rows = glue(rowsIn)
        val out = mutableListOf<Pair<String, Double>>()
        for (raw in rows) {
            val row = raw.trim()
            val q = QTY.find(row)
            if (q != null && row.count { it.isLetter() } < 3) {
                // « 2 x 1,25 » : prix unitaire de l'article précédent
                if (out.isNotEmpty()) out[out.size - 1] = out.last().first to num(q.groupValues[2])
                continue
            }
            val m = PRICE.find(row) ?: continue
            val price = num(m.groupValues[1])
            if (price <= 0 || price > 500) continue
            var label = row.substring(0, m.range.first).trim().trim('*', '-', '.', ':')
            label = label.replace(Regex("^\\d{6,}\\s*"), "") // code-barres
                .replace(Regex("\\s+\\d+([.,]\\d+)?\\s*(kg|g)?\\s*[xX*]\\s*\\d+[.,]\\d{2}.*$"), "") // « 0,450 kg x 3,20 »
                .replace(Regex("\\s{2,}"), " ").trim()
            val n = norm(label)
            if (label.count { it.isLetter() } < 3) continue
            if (SKIP.any { n.contains(it) }) continue
            out += label to price
        }
        return out
    }

    /** Produit le plus probable pour un libellé de ticket. */
    fun match(label: String, products: List<Hist>, catalog: List<String>): Pair<String, Boolean>? {
        val n = norm(label)
        products.firstOrNull { n in it.aliases }?.let { return it.name to true }
        val lt = n.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        fun score(name: String): Double {
            val pt = norm(name).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in setOf("les", "des", "aux", "avec") }
            if (pt.isEmpty()) return 0.0
            var hit = 0
            var strong = false
            for (p in pt) {
                val ok = lt.any { l -> (l.length >= 3 && p.startsWith(l)) || (p.length >= 3 && l.startsWith(p)) || p.trimEnd('s') == l.trimEnd('s') }
                if (ok) { hit++; if (p.length >= 4) strong = true }
            }
            return if (strong) hit.toDouble() / pt.size else 0.0
        }
        products.map { it to score(it.name) }.filter { it.second >= 0.5 }.maxByOrNull { it.second }?.let { return it.first.name to true }
        catalog.map { it to score(it) }.filter { it.second >= 0.6 }.maxByOrNull { it.second }?.let { return it.first to false }
        return null
    }
}

private fun decode(ctx: Context, uri: Uri, max: Int = 2200): Bitmap {
    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > max * 2) sample *= 2
    var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    val rot = when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    val scale = max.toFloat() / maxOf(bmp.width, bmp.height)
    val m = Matrix().apply { if (scale < 1f) postScale(scale, scale); if (rot != 0f) postRotate(rot) }
    bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    return bmp
}

/** Reconnaissance du texte (sur le téléphone, sans internet) puis regroupement par rangée. */
private suspend fun ocrRows(bmp: Bitmap): List<String> {
    val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val text = rec.process(InputImage.fromBitmap(bmp, 0)).await()
    data class L(val t: String, val cy: Float, val h: Float, val x: Int)
    val lines = text.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
        val r = l.boundingBox ?: return@mapNotNull null
        L(l.text, r.exactCenterY(), r.height().toFloat(), r.left)
    }.sortedBy { it.cy }
    val rows = mutableListOf<MutableList<L>>()
    for (l in lines) {
        val last = rows.lastOrNull()
        if (last != null && kotlin.math.abs(last.map { it.cy }.average() - l.cy) < l.h * 0.75) last += l else rows += mutableListOf(l)
    }
    rec.close()
    return rows.map { r -> r.sortedBy { it.x }.joinToString(" ") { it.t } }
}

/** Onglet « Tickets » : photo du ticket de caisse -> prix des produits, par magasin. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReceiptScreen(modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val d by Store.data.collectAsState()
    val shopLists = d.visibleLists.filter { !it.isTodo }
    var listId by remember { mutableStateOf(shopLists.firstOrNull()?.id ?: "") }
    var store by remember { mutableStateOf<String?>(null) }
    val lines = remember { mutableStateListOf<ReceiptLine>() }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf<Int?>(null) }
    var raw by remember { mutableStateOf<List<String>>(emptyList()) }
    var showRaw by remember { mutableStateOf(false) }
    val list = d.list(listId)
    if (list != null && list.stores.size == 1) store = list.stores.first()

    fun analyse(uri: Uri) {
        busy = true; msg = ""; lines.clear()
        scope.launch {
            try {
                val bmp = withContext(Dispatchers.Default) { decode(ctx, uri) }
                val rows = kotlinx.coroutines.withTimeout(60_000) { ocrRows(bmp) }
                raw = rows
                val parsed = ReceiptParser.parse(rows)
                val dd = Store.data.value
                val prods = dd.products.filter { it.listId == listId }
                val cat = Catalog.products(dd.list(listId)?.type ?: "")
                parsed.forEach { (label, price) ->
                    val m = ReceiptParser.match(label, prods, cat)
                    lines += ReceiptLine(label, price, m?.first, m?.second == true, keep = m != null)
                }
                msg = if (rows.isEmpty()) "Aucun texte lu : photo trop floue ou trop sombre ? Reprends-la bien à plat, avec de la lumière."
                    else if (parsed.isEmpty()) "${rows.size} lignes de texte lues, mais aucune ligne « article + prix » reconnue. Appuie sur « Voir le texte lu » et envoie-moi une capture."
                    else "${parsed.size} lignes lues · ${lines.count { it.keep }} associées. Vérifie avant d'enregistrer."
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                msg = "La lecture a pris trop de temps. Réessaie avec une photo plus nette, ticket bien à plat."
            } catch (e: Exception) {
                msg = "Lecture impossible : ${e.message}"
            } finally { busy = false }
        }
    }

    var camUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) camUri?.let { analyse(it) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { u -> analyse(u) } }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Tickets de caisse", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(
                "Photographie un ticket : les prix sont lus sur le téléphone et rangés dans les produits du magasin choisi. " +
                    "Les associations que tu valides sont retenues pour les prochains tickets.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Text("Magasin", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                shopLists.forEach { l -> FilterChip(listId == l.id, { listId = l.id; store = null; lines.clear() }, label = { Text(l.name) }) }
            }
            if (list != null && list.hasSubStores) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                list.stores.forEach { st -> FilterChip(store == st, { store = st }, label = { Text(st) }) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && list != null, onClick = {
                    val f = File(File(ctx.cacheDir, "camera").apply { mkdirs() }, "ticket.jpg")
                    val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    camUri = u
                    camera.launch(u)
                }) { Text("Photographier un ticket") }
                OutlinedButton(enabled = !busy && list != null, onClick = {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("Galerie") }
            }
            if (list != null && list.hasSubStores && store == null) Text(
                "Choisis d'abord le magasin pour des prix précis par magasin (sinon : prix commun à la liste).",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (busy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Text("  Lecture du ticket…") } }
        if (msg.isNotBlank()) item { Text(msg, fontSize = 13.sp) }
        if (raw.isNotEmpty()) item {
            TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "Masquer le texte lu" else "Voir le texte lu (${raw.size} lignes)") }
            if (showRaw) Text(raw.joinToString("\n"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(lines) { i, l ->
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(l.keep && l.product != null, { lines[i] = l.copy(keep = it) }, enabled = l.product != null)
                    Column(Modifier.weight(1f).clickable { picking = i }) {
                        Text(l.label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            when {
                                l.product == null -> "→ choisir un produit"
                                l.known -> "→ ${l.product}"
                                else -> "→ ${l.product} (nouveau)"
                            },
                            fontWeight = FontWeight.SemiBold,
                            color = if (l.product == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    var txt by remember(l.label, i) { mutableStateOf(formatPrice(l.price)) }
                    OutlinedTextField(
                        txt, { txt = it; parsePrice(it)?.let { p -> lines[i] = lines[i].copy(price = p) } },
                        singleLine = true, modifier = Modifier.width(96.dp), suffix = { Text("€") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            }
        }
        if (lines.any { it.keep && it.product != null }) item {
            val n = lines.count { it.keep && it.product != null }
            Button(onClick = {
                lines.filter { it.keep && it.product != null }.forEach {
                    Ops.setPrice(listId, it.product!!, it.price, store, alias = it.label)
                }
                msg = "$n prix enregistrés" + (store?.let { " pour $it" } ?: "") + "."
                lines.clear()
            }, modifier = Modifier.fillMaxWidth()) { Text("Enregistrer $n prix") }
        }
    }

    picking?.let { i ->
        if (i < lines.size) ProductPicker(d, listId, lines[i].label, onDismiss = { picking = null }) { name, known ->
            lines[i] = lines[i].copy(product = name, known = known, keep = name != null)
            picking = null
        }
    }
}

/** Choix du produit correspondant à une ligne de ticket. */
@Composable
private fun ProductPicker(d: AppData, listId: String, label: String, onDismiss: () -> Unit, onPick: (String?, Boolean) -> Unit) {
    var q by remember { mutableStateOf("") }
    val prods = d.products.filter { it.listId == listId }.map { it.name }
    val cat = Catalog.products(d.list(listId)?.type ?: "")
    val nq = norm(q)
    val res = (prods.map { it to true } + cat.filter { it !in prods }.map { it to false })
        .filter { nq.isBlank() || norm(it.first).contains(nq) }.take(60)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("« $label »") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Rechercher un produit") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (q.isNotBlank()) TextButton(onClick = { onPick(q.trim().replaceFirstChar { it.uppercase() }, false) }) {
                    Text("Créer le produit « ${q.trim()} »")
                }
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(res) { (name, known) ->
                        Text(
                            name + if (known) "" else "  (catalogue)",
                            modifier = Modifier.fillMaxWidth().clickable { onPick(name, known) }.padding(vertical = 10.dp),
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(null, false) }) { Text("Ignorer cette ligne") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
