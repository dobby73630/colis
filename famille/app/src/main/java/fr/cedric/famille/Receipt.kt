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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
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
data class ReceiptLine(
    val label: String, val price: Double, val product: String?, val known: Boolean, val keep: Boolean,
    val qty: Double = 1.0, val unit: String = "", val total: Double = price,
)

/** Mot lu sur la photo : texte et position horizontale (fractions de la largeur de l'image). */
data class OcrWord(val t: String, val x0: Float, val x1: Float) { val cx get() = (x0 + x1) / 2 }

/** Rangée de texte du ticket. */
data class OcrRow(val words: List<OcrWord>, val y: Float) { val text get() = words.joinToString(" ") { it.t } }

/** Rôle d'une colonne du ticket. */
enum class ColRole(val label: String, val color: Long) {
    QTY("Quantité", 0xFF3B82F6), LABEL("Article", 0xFF22A06B), UNIT("Prix unitaire", 0xFFE8A317),
    TOTAL("Prix total", 0xFFE5484D), IGNORE("Ignorer", 0xFF8A8F98);
    fun next() = entries[(ordinal + 1) % entries.size]
}

/**
 * Disposition des colonnes d'un ticket : séparateurs (de 0 à 1 sur la largeur
 * du texte) et rôle de chaque colonne. Retenue par magasin.
 */
data class ColTemplate(val dividers: List<Float>, val roles: List<ColRole>) {
    fun encode() = dividers.joinToString(",") { "%.4f".format(Locale.US, it) } + "|" + roles.joinToString(",") { it.name }
    companion object {
        val DEFAULT = ColTemplate(listOf(0.10f, 0.72f), listOf(ColRole.QTY, ColRole.LABEL, ColRole.TOTAL))
        fun decode(s: String?): ColTemplate? = runCatching {
            val (a, b) = s!!.split("|")
            val d = if (a.isBlank()) emptyList() else a.split(",").map { it.toFloat() }
            val r = b.split(",").map { ColRole.valueOf(it) }
            if (r.size == d.size + 1) ColTemplate(d, r) else null
        }.getOrNull()
    }
}

/** Ligne d'article lue sur le ticket. */
data class Parsed(val label: String, val qty: Double, val unit: String, val unitPrice: Double, val total: Double)

object ReceiptParser {
    private const val P = "(\\d{1,4}\\s?[.,]\\s?\\d{2})"
    // un ou deux prix en fin de ligne (prix unitaire puis prix total), puis €, EUR, code TVA…
    private val PRICES = Regex(P + "(?:\\s*€)?(?:\\s+" + P + ")?\\s*(?:€|EUR|E)?\\s*[A-Z0-9*]{0,2}\\s*$")
    private val ONLY_PRICES = Regex("^\\s*" + P + "(?:\\s*€)?(?:\\s+" + P + ")?\\s*(?:€|EUR|E)?\\s*[A-Z0-9*]{0,2}\\s*$")
    // quantité en tête : « 20 un », « 0.882 kg », « 2 x », « 1 / un »
    private val LEAD = Regex("^(\\d{1,3}(?:[.,]\\d{1,3})?)[\\s/|]*(un|kg|g|pce|pc|x)?\\b[\\s/|]*(.+)$", RegexOption.IGNORE_CASE)
    private val QTY = Regex("^(?:q(?:te|té)?\\s*:?\\s*)?(\\d{1,3})\\s*[xX*]\\s*(\\d{1,4}[.,]\\d{2})", RegexOption.IGNORE_CASE)
    // code TVA entre parenthèses après le prix : « 3.30 (02) » (Biocoop)
    private val VAT_CODE = Regex("(\\d[.,]\\s?\\d{2})\\s*(?:€|EUR)?\\s*\\(\\s*[0-9OoA-D]{1,2}\\s*\\)?\\s*$")
    /** Lettres d'une ligne, sans les unités (Eur, €/kg, Qte) : sert à repérer les lignes « 4 x 2.70 Eur ». */
    private fun letters(row: String) = row.replace(Regex("(?i)euros?|eur|kg|q(te|té)"), "").count { it.isLetter() }
    // ligne de pesée sous l'article : « 0,740 kg x 2,00 €/kg »
    private val WEIGHT = Regex("^(?:q(?:te|té)?\\s*:?\\s*)?(\\d{1,3}[.,]\\d{1,3})\\s*kg\\s*[xX*]?\\s*(\\d{1,4}[.,]\\d{2})", RegexOption.IGNORE_CASE)
    private val SKIP = listOf(
        "total", "tva", "carte", "cb ", "c.b", "espece", "rendu", "monnaie", "a payer", "montant", "ticket",
        "avoir", "fidelite", "points", "ttc", "solde", "paiement", "credit", "debit", "articles", "article(s)",
        "net ", "remise", "reduction", "bon ", "caisse", "merci", "siret", "tel ", "date", "heure", "vendeur",
        "client", "serveur", "impression", "encaiss", "ouvert", "nombre de lignes", "obtenu",
    )

    private fun num(s: String) = s.replace(" ", "").replace(",", ".").toDouble()

    /**
     * Ticket un peu penché : le libellé et les prix peuvent tomber sur deux
     * rangées différentes. Une rangée qui n'est que des prix est recollée au
     * libellé sans prix juste au-dessus.
     */
    private fun glue(rows: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (r in rows) {
            val prev = out.lastOrNull()
            if (prev != null && ONLY_PRICES.matches(r) && PRICES.find(prev) == null && prev.count { it.isLetter() } >= 3) {
                out[out.size - 1] = "$prev ${r.trim()}"
            } else out += r
        }
        return out
    }

    /** Ligne de détail sous un article (« 4 x 2.70 Eur », « Qte : 0.280 kg x 30.10 Eur/kg ») -> article corrigé. */
    private fun subLine(row: String, last: Parsed): Parsed? {
        val w = WEIGHT.find(row)
        if (w != null && letters(row) <= 2) return last.copy(qty = num(w.groupValues[1]), unit = "kg", unitPrice = num(w.groupValues[2]))
        val q = QTY.find(row)
        if (q != null && letters(row) < 3) return last.copy(qty = q.groupValues[1].toDouble(), unitPrice = num(q.groupValues[2]))
        return null
    }

    private val ANY_PRICE = Regex(P)

    /**
     * Lecture « par colonnes » : chaque mot est rangé dans la colonne où il se
     * trouve sur la photo (quantité, article, prix unitaire, prix total).
     * [minX]..[maxX] = largeur occupée par le texte, à laquelle se rapportent les séparateurs.
     */
    fun parseColumns(rows: List<OcrRow>, t: ColTemplate, minX: Float, maxX: Float): List<Parsed> {
        val w = (maxX - minX).coerceAtLeast(0.01f)
        val out = mutableListOf<Parsed>()
        for (r in rows) {
            val cols = HashMap<ColRole, MutableList<String>>()
            for (wd in r.words) {
                val x = (wd.cx - minX) / w
                val i = t.dividers.count { x > it }
                cols.getOrPut(t.roles.getOrElse(i) { ColRole.IGNORE }) { mutableListOf() } += wd.t
            }
            fun txt(role: ColRole) = cols[role]?.joinToString(" ")?.trim() ?: ""
            val full = r.text.replace(Regex("\\s+"), " ").trim()
            var label = txt(ColRole.LABEL).replace(VAT_CODE, "$1")
            val priceTxt = txt(ColRole.TOTAL).ifBlank { txt(ColRole.UNIT) }.replace(VAT_CODE, "$1")
            val total = ANY_PRICE.findAll(priceTxt).lastOrNull()?.let { num(it.value) }
            if (total == null) {
                // pas de prix dans la colonne : ligne de détail de l'article précédent ?
                if (out.isNotEmpty()) subLine(full, out.last())?.let { out[out.size - 1] = it }
                continue
            }
            if (SKIP.any { norm(full).contains(it) }) continue
            var qty: Double? = null
            var unit = ""
            Regex("(\\d{1,3}(?:[.,]\\d{1,3})?)\\s*(kg|g)?", RegexOption.IGNORE_CASE).find(txt(ColRole.QTY))?.let {
                qty = it.groupValues[1].replace(",", ".").toDouble(); unit = it.groupValues[2].lowercase()
            }
            if (qty == null) LEAD.find(label)?.takeIf { Regex("[A-Za-zÀ-ÿ]{3}").containsMatchIn(it.groupValues[3]) }?.let {
                qty = it.groupValues[1].replace(",", ".").toDouble(); unit = it.groupValues[2].lowercase(); label = it.groupValues[3]
            }
            label = label.replace(Regex("^\\d{6,}\\s*"), "").trim('*', '-', '.', ':', ' ')
            if (label.count { it.isLetter() } < 3) {
                if (out.isNotEmpty()) subLine(full, out.last())?.let { out[out.size - 1] = it }
                continue
            }
            val q = qty
            val up = ANY_PRICE.find(txt(ColRole.UNIT).takeIf { cols.containsKey(ColRole.TOTAL) } ?: "")?.let { num(it.value) }
                ?: if (q != null && q > 1 && unit != "kg" && unit != "g") total / q else total
            if (up <= 0 || up > 500) continue
            val qk = if (unit == "g") q?.div(1000) else q
            out += Parsed(label, qk ?: Math.round(total / up * 1000) / 1000.0, if (unit == "g") "kg" else unit, up, total)
        }
        return out
    }

    /** Rangées de texte -> articles (quantité, unité, prix unitaire, total). */
    fun parse(rowsIn: List<String>): List<Parsed> {
        val out = mutableListOf<Parsed>()
        for (raw in glue(rowsIn)) {
            val row = raw.trim().replace(Regex("\\s+"), " ").replace(VAT_CODE, "$1")
            val n = norm(row)
            val w = WEIGHT.find(row)
            if (w != null && letters(row) <= 2 && out.isNotEmpty()) {
                val last = out.last()
                out[out.size - 1] = last.copy(qty = num(w.groupValues[1]), unit = "kg", unitPrice = num(w.groupValues[2]))
                continue
            }
            val q = QTY.find(row)
            if (q != null && letters(row) < 3) {
                // « 2 x 1,25 » sur sa propre ligne : quantité et prix unitaire de l'article précédent
                if (out.isNotEmpty()) {
                    val last = out.last()
                    val qty = q.groupValues[1].toDouble()
                    out[out.size - 1] = last.copy(qty = qty, unitPrice = num(q.groupValues[2]))
                }
                continue
            }
            if (SKIP.any { n.contains(it) }) continue
            val m = PRICES.find(row) ?: continue
            val p1 = num(m.groupValues[1])
            val p2 = m.groupValues[2].takeIf { it.isNotBlank() }?.let { num(it) }
            var label = row.substring(0, m.range.first).trim()
            var qty: Double? = null
            var unit = ""
            val lm = LEAD.find(label)
            if (lm != null && Regex("[A-Za-zÀ-ÿ]{3}").containsMatchIn(lm.groupValues[3])) {
                qty = lm.groupValues[1].replace(",", ".").toDouble()
                unit = lm.groupValues[2].lowercase()
                label = lm.groupValues[3].trim()
            }
            label = label.replace(Regex("^\\d{6,}\\s*"), "").trim('*', '-', '.', ':', ' ')
            if (label.count { it.isLetter() } < 3) continue
            val unitPrice: Double
            val total: Double
            if (p2 != null) { unitPrice = p1; total = p2 }
            else {
                total = p1
                unitPrice = if (qty != null && qty > 1 && unit != "kg" && unit != "g") p1 / qty else p1
            }
            if (unitPrice <= 0 || unitPrice > 500) continue
            val finalQty = qty ?: if (unitPrice > 0) Math.round(total / unitPrice * 1000) / 1000.0 else 1.0
            out += Parsed(label, finalQty, unit, unitPrice, total)
        }
        return out
    }

    /** Produit le plus probable pour un libellé de ticket. */
    fun match(label: String, products: List<Hist>, catalog: List<String>): Pair<String, Boolean>? {
        val n = norm(label)
        products.firstOrNull { n in it.aliases }?.let { return it.name to true }
        val lt = n.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        val labelSig = lt.filter { it.length >= 3 && it.any { c -> c.isLetter() } }
        fun same(p: String, l: String) = (l.length >= 3 && p.startsWith(l)) || (p.length >= 3 && l.startsWith(p)) || p.trimEnd('s') == l.trimEnd('s')
        /** Ressemblance dans les deux sens : le produit doit couvrir le libellé, et le libellé le produit. */
        fun score(name: String): Double {
            val pt = norm(name).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in setOf("les", "des", "aux", "avec") }
            if (pt.isEmpty() || labelSig.isEmpty()) return 0.0
            var hit = 0
            var strong = false
            for (p in pt) if (lt.any { l -> same(p, l) }) { hit++; if (p.length >= 4) strong = true }
            val back = labelSig.count { l -> pt.any { p -> same(p, l) } }.toDouble() / labelSig.size
            return if (strong && back >= 0.4) hit.toDouble() / pt.size else 0.0
        }
        products.map { it to score(it.name) }.filter { it.second >= 0.67 }.maxByOrNull { it.second }?.let { return it.first.name to true }
        catalog.map { it to score(it) }.filter { it.second >= 0.67 }.maxByOrNull { it.second }?.let { return it.first to false }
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

/** Reconnaissance du texte (sur le téléphone, sans internet) puis regroupement par rangée, mot par mot. */
private suspend fun ocrRows(bmp: Bitmap): List<OcrRow> {
    val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val text = rec.process(InputImage.fromBitmap(bmp, 0)).await()
    data class L(val words: List<OcrWord>, val cy: Float, val h: Float)
    val wf = bmp.width.toFloat()
    val lines = text.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
        val r = l.boundingBox ?: return@mapNotNull null
        val ws = l.elements.mapNotNull { e -> e.boundingBox?.let { bb -> OcrWord(e.text, bb.left / wf, bb.right / wf) } }
            .ifEmpty { listOf(OcrWord(l.text, r.left / wf, r.right / wf)) }
        L(ws, r.exactCenterY(), r.height().toFloat())
    }.sortedBy { it.cy }
    val rows = mutableListOf<MutableList<L>>()
    for (l in lines) {
        val last = rows.lastOrNull()
        if (last != null && kotlin.math.abs(last.map { it.cy }.average() - l.cy) < l.h * 0.75) last += l else rows += mutableListOf(l)
    }
    rec.close()
    return rows.map { r -> OcrRow(r.flatMap { it.words }.sortedBy { it.x0 }, r.map { it.cy }.average().toFloat() / bmp.height) }
}

/** Onglet « Tickets » : photo du ticket de caisse -> prix des produits, par magasin. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReceiptScreen(modifier: Modifier, demo: Pair<Bitmap, List<OcrRow>>? = null) {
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
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var allRows by remember { mutableStateOf<List<OcrRow>>(emptyList()) }
    val tprefs = remember { ctx.getSharedPreferences("tickets", Context.MODE_PRIVATE) }
    var colMode by remember { mutableStateOf(false) }
    var tpl by remember { mutableStateOf(ColTemplate.DEFAULT) }
    var tplSaved by remember { mutableStateOf(false) }
    fun tplKey() = "tpl_" + listId + "|" + (store ?: "")
    var top by remember { mutableStateOf(0f) }
    var bottom by remember { mutableStateOf(1f) }
    var showRaw by remember { mutableStateOf(false) }
    val list = d.list(listId)
    if (list != null && list.stores.size == 1) store = list.stores.first()

    /** Lignes d'articles de la zone choisie (entre les deux barres). */
    fun zoneRows() = allRows.filter { it.y in top..bottom }
    fun extent(): Pair<Float, Float> {
        val ws = zoneRows().flatMap { it.words }
        return (ws.minOfOrNull { it.x0 } ?: 0f) to (ws.maxOfOrNull { it.x1 } ?: 1f)
    }

    fun applyZone() {
        val zr = zoneRows()
        val rows = zr.map { it.text }
        raw = rows
        val parsed = if (colMode) {
            val (a, b) = extent()
            tprefs.edit().putString(tplKey(), tpl.encode()).apply()
            tplSaved = true
            ReceiptParser.parseColumns(zr, tpl, a, b)
        } else ReceiptParser.parse(rows)
        val dd = Store.data.value
        val prods = dd.products.filter { it.listId == listId }
        val cat = Catalog.products(dd.list(listId)?.type ?: "")
        lines.clear()
        parsed.forEach { p ->
            val m = ReceiptParser.match(p.label, prods, cat)
            lines += ReceiptLine(p.label, p.unitPrice, m?.first, m?.second == true, keep = m?.second == true, qty = p.qty, unit = p.unit, total = p.total)
        }
        msg = if (allRows.isEmpty()) msg
            else if (parsed.isEmpty()) (if (colMode) "Aucun article lu : vérifie que la colonne « Prix total » tombe bien sur les prix."
                else "Aucune ligne « article + prix » lue. Passe en lecture « Par colonnes » et place les colonnes sur la photo.")
            else "${parsed.size} articles lus · ${lines.count { it.keep }} reconnus" +
                (lines.count { !it.keep && it.product != null }.takeIf { it > 0 }?.let { " · $it suggestions à cocher" } ?: "") +
                (if (colMode) " · colonnes retenues pour ${store ?: list?.name ?: "ce magasin"}" else "") +
                ". Vérifie avant d'enregistrer."
    }

    fun analyse(uri: Uri) {
        busy = true; msg = ""; lines.clear(); shot = null; allRows = emptyList()
        scope.launch {
            try {
                val bmp = withContext(Dispatchers.Default) { decode(ctx, uri) }
                val rr = kotlinx.coroutines.withTimeout(60_000) { ocrRows(bmp) }
                shot = bmp
                allRows = rr
                // disposition déjà retenue pour ce magasin ?
                ColTemplate.decode(tprefs.getString(tplKey(), null))?.let { tpl = it; colMode = true }
                // zone de départ : de la 1re à la dernière ligne d'article reconnue
                val hits = rr.filter { ReceiptParser.parse(listOf(it.text)).isNotEmpty() }
                top = ((hits.firstOrNull()?.y ?: 0f) - 0.015f).coerceAtLeast(0f)
                bottom = ((hits.lastOrNull()?.y ?: 1f) + 0.015f).coerceAtMost(1f)
                applyZone()
                if (rr.isEmpty()) msg = "Aucun texte lu : photo trop floue ou trop sombre ? Reprends-la bien à plat, avec de la lumière."
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                msg = "La lecture a pris trop de temps. Réessaie avec une photo plus nette, ticket bien à plat."
            } catch (e: Exception) {
                msg = "Lecture impossible : ${e.message}"
            } finally { busy = false }
        }
    }

    // aperçu pour les captures d'écran automatiques
    androidx.compose.runtime.LaunchedEffect(demo) {
        demo?.let { (b, r) -> shot = b; allRows = r; colMode = true; top = 0.05f; bottom = 0.6f; applyZone() }
    }

    // changement de magasin après la photo : reprendre sa disposition de colonnes
    androidx.compose.runtime.LaunchedEffect(listId, store) {
        if (allRows.isNotEmpty()) {
            ColTemplate.decode(tprefs.getString(tplKey(), null))?.let { tpl = it; colMode = true }
            applyZone()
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
        shot?.let { b ->
            item {
                Text("Lecture", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!colMode, { colMode = false; applyZone() }, label = { Text("Automatique") })
                    FilterChip(colMode, { colMode = true; applyZone() }, label = { Text("Par colonnes") })
                }
                Text(
                    if (colMode) "Barres vertes : haut et bas des articles. Ronds blancs : glisse-les pour séparer les colonnes. " +
                        "Touche une étiquette de couleur pour changer le rôle de la colonne. La disposition est retenue pour ce magasin."
                    else "Fais glisser les deux barres vertes pour encadrer seulement les lignes d'articles (sans l'en-tête ni le total).",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val (ea, eb) = extent()
                CropBox(
                    b, top, bottom, onChange = { t, bo -> top = t; bottom = bo }, onDone = { applyZone() },
                    columns = if (colMode) tpl.dividers.map { ea + it * (eb - ea) } else null,
                    roles = tpl.roles,
                    onColumn = { i, abs ->
                        val dn = ((abs - ea) / (eb - ea).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                        val lo = tpl.dividers.getOrNull(i - 1)?.plus(0.02f) ?: 0f
                        val hi = tpl.dividers.getOrNull(i + 1)?.minus(0.02f) ?: 1f
                        tpl = tpl.copy(dividers = tpl.dividers.toMutableList().also { it[i] = dn.coerceIn(lo, hi) })
                    },
                )
                if (colMode) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 8.dp)) {
                        tpl.roles.forEachIndexed { i, r ->
                            Text(
                                "${i + 1}. ${r.label}", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(androidx.compose.ui.graphics.Color(r.color))
                                    .clickable { tpl = tpl.copy(roles = tpl.roles.toMutableList().also { it[i] = r.next() }); applyZone() }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        TextButton(enabled = tpl.roles.size < 6, onClick = {
                            // coupe la colonne la plus large en deux
                            val bounds = listOf(0f) + tpl.dividers + listOf(1f)
                            val i = (0 until bounds.size - 1).maxBy { bounds[it + 1] - bounds[it] }
                            val mid = (bounds[i] + bounds[i + 1]) / 2
                            tpl = ColTemplate(
                                tpl.dividers.toMutableList().also { it.add(i, mid) },
                                tpl.roles.toMutableList().also { it.add(i + 1, ColRole.IGNORE) },
                            )
                            applyZone()
                        }) { Text("+ Colonne") }
                        TextButton(enabled = tpl.roles.size > 2, onClick = {
                            tpl = ColTemplate(tpl.dividers.dropLast(1), tpl.roles.dropLast(1)); applyZone()
                        }) { Text("− Colonne") }
                        TextButton(onClick = { tpl = ColTemplate.DEFAULT; applyZone() }) { Text("Réinitialiser") }
                    }
                }
            }
        }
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
                            (if (l.unit == "kg" || l.unit == "g") String.format(Locale.FRENCH, "%.3f kg × prix au kg", l.qty)
                            else String.format(Locale.FRENCH, "%s × prix unitaire", if (l.qty % 1.0 == 0.0) l.qty.toInt().toString() else l.qty.toString())) +
                                String.format(Locale.FRENCH, " = %.2f €", l.total),
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            when {
                                l.product == null -> "→ choisir un produit"
                                l.known -> "→ ${l.product}"
                                l.keep -> "→ ${l.product} (nouveau)"
                                else -> "→ ${l.product} ?"
                            },
                            fontWeight = FontWeight.SemiBold,
                            color = if (l.product == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        if (!l.keep && l.product != null) Text("Suggestion : coche la case pour valider", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary)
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
        if (shot != null) item {
            TextButton(onClick = {
                lines += ReceiptLine("Ligne ajoutée à la main", 0.0, null, known = false, keep = false)
                picking = lines.size - 1
            }) { Text("+ Ajouter une ligne oubliée") }
        }
        if (lines.any { it.keep && it.product != null }) item {
            val n = lines.count { it.keep && it.product != null && it.price > 0 }
            Button(onClick = {
                lines.filter { it.keep && it.product != null && it.price > 0 }.forEach {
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
                val fromLabel = label.lowercase(Locale.FRENCH).replace(Regex("\\s+\\*.*$"), "").trim().replaceFirstChar { it.uppercase() }
                val newName = q.trim().ifBlank { fromLabel }.replaceFirstChar { it.uppercase() }
                if (newName.isNotBlank() && newName != "Ligne ajoutée à la main") TextButton(onClick = { onPick(newName, false) }) {
                    Text("Créer le produit « $newName »")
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


/** Photo du ticket avec deux barres à faire glisser pour délimiter la zone des articles. */
@Composable
private fun CropBox(
    b: Bitmap, top: Float, bottom: Float, onChange: (Float, Float) -> Unit, onDone: () -> Unit,
    columns: List<Float>? = null, roles: List<ColRole> = emptyList(), onColumn: (Int, Float) -> Unit = { _, _ -> },
) {
    var wpx by remember { mutableStateOf(1f) }
    val curCols by androidx.compose.runtime.rememberUpdatedState(columns)
    val img = remember(b) { b.asImageBitmap() }
    var h by remember { mutableStateOf(1f) }
    val curTop by androidx.compose.runtime.rememberUpdatedState(top)
    val curBottom by androidx.compose.runtime.rememberUpdatedState(bottom)
    val green = androidx.compose.ui.graphics.Color(0xFF5CC28D)
    val dim = androidx.compose.ui.graphics.Color(0x99000000)
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height)
            .onSizeChanged { h = it.height.toFloat().coerceAtLeast(1f); wpx = it.width.toFloat().coerceAtLeast(1f) },
    ) {
        Image(img, "Ticket", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        // zones grisées hors sélection
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawRect(dim, size = androidx.compose.ui.geometry.Size(size.width, size.height * top))
            drawRect(dim, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * bottom),
                size = androidx.compose.ui.geometry.Size(size.width, size.height * (1 - bottom)))
            if (columns != null) {
                val bounds = listOf(0f) + columns + listOf(1f)
                for (i in 0 until bounds.size - 1) {
                    val c = androidx.compose.ui.graphics.Color(roles.getOrElse(i) { ColRole.IGNORE }.color)
                    drawRect(c.copy(alpha = 0.22f), topLeft = androidx.compose.ui.geometry.Offset(size.width * bounds[i], size.height * top),
                        size = androidx.compose.ui.geometry.Size(size.width * (bounds[i + 1] - bounds[i]), size.height * (bottom - top)))
                }
                columns.forEach { x ->
                    drawLine(androidx.compose.ui.graphics.Color.White, androidx.compose.ui.geometry.Offset(size.width * x, size.height * top),
                        androidx.compose.ui.geometry.Offset(size.width * x, size.height * bottom), strokeWidth = 5f)
                }
            }
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        listOf(true, false).forEach { isTop ->
            val pos = if (isTop) top else bottom
            Box(
                Modifier.fillMaxWidth().height(36.dp)
                    .offset { androidx.compose.ui.unit.IntOffset(0, (pos * h - with(density) { 18.dp.toPx() }).toInt()) }
                    .pointerInput(isTop) {
                        detectVerticalDragGestures(onDragEnd = { onDone() }) { change, dy ->
                            change.consume()
                            val f = dy / h
                            if (isTop) onChange((curTop + f).coerceIn(0f, curBottom - 0.02f), curBottom)
                            else onChange(curTop, (curBottom + f).coerceIn(curTop + 0.02f, 1f))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxWidth().height(4.dp).background(green))
                Box(Modifier.size(28.dp).clip(CircleShape).background(green))
            }
        }
        // poignées des séparateurs de colonnes, au milieu de la zone
        columns?.forEachIndexed { i, x ->
            Box(
                Modifier.size(40.dp)
                    .offset { androidx.compose.ui.unit.IntOffset(
                        (x * wpx - with(density) { 20.dp.toPx() }).toInt(),
                        (((top + bottom) / 2) * h - with(density) { 20.dp.toPx() }).toInt(),
                    ) }
                    .pointerInput(i) {
                        detectHorizontalDragGestures(onDragEnd = { onDone() }) { change, dx ->
                            change.consume()
                            val cur = curCols?.getOrNull(i) ?: return@detectHorizontalDragGestures
                            onColumn(i, (cur + dx / wpx).coerceIn(0f, 1f))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.White), contentAlignment = Alignment.Center) {
                    Text("⇔", fontSize = 13.sp, color = androidx.compose.ui.graphics.Color.Black)
                }
            }
        }
    }
}
