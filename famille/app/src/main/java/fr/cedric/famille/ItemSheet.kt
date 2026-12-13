package fr.cedric.famille

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Item
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.newId
import fr.cedric.famille.core.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemSheet(item: Item, d: AppData, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val list = d.list(item.listId)
    var name by remember { mutableStateOf(item.name) }
    var qty by remember { mutableStateOf(item.qty) }
    var note by remember { mutableStateOf(item.note) }
    var rayon by remember { mutableStateOf(item.rayon) }
    var photo by remember { mutableStateOf(item.photo) }
    var stores by remember { mutableStateOf(item.stores.toSet()) }
    var who by remember { mutableStateOf(item.who) }
    var recur by remember { mutableStateOf(item.recurDays > 0) }
    var days by remember { mutableStateOf(if (item.recurDays > 0) item.recurDays else 7) }
    val oldPrice = d.priceOf(item.listId, item.name)
    var price by remember { mutableStateOf(oldPrice?.let { formatPrice(it) } ?: "") }
    var rayonMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var pendingPhoto by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingPhoto
        if (ok && uri != null) savePhoto(ctx, uri)?.let { photo = it }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) savePhoto(ctx, uri)?.let { photo = it }
    }

    fun current() = item.copy(
        name = name.trim().ifBlank { item.name }, qty = qty.trim(), note = note.trim(), rayon = rayon, photo = photo,
        recurDays = if (recur) days else 0,
        stores = list?.stores?.filter { it in stores } ?: emptyList(),
        who = who,
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            if (list != null && !list.isTodo) Box {
                OutlinedButton(onClick = { rayonMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Rayon : " + rayon.ifBlank { "Divers" }, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(expanded = rayonMenu, onDismissRequest = { rayonMenu = false }) {
                    (list.rayons.ifEmpty { listOf("Divers") }).forEach { r ->
                        DropdownMenuItem(text = { Text(r) }, onClick = { rayon = r; rayonMenu = false })
                    }
                }
            }

            if (list != null && list.isTodo) {
                Text("Pour qui ?", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(who.isBlank(), { who = "" }, label = { Text("Personne en particulier") })
                    d.members.forEach { m -> FilterChip(who == m.id, { who = m.id }, label = { Text(m.name) }) }
                    FilterChip(who == "both", { who = "both" }, label = { Text("Les deux") })
                }
            }
            val sp = d.products.firstOrNull { it.listId == item.listId && fr.cedric.famille.core.norm(it.name) == fr.cedric.famille.core.norm(item.name) }?.storePrices.orEmpty()
            if (sp.size >= 2) {
                val sorted = sp.toList().sortedBy { it.second }
                Text(
                    "Prix par magasin : " + sorted.joinToString("  ·  ") { (k, v) -> String.format(Locale.FRENCH, "%s %.2f €", k, v) } +
                        "  → moins cher chez " + sorted.first().first,
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.primary,
                )
            }
            if (list != null && list.hasSubStores) {
                Text("Où l'acheter", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(stores.isEmpty(), { stores = emptySet() }, label = { Text("Tous les magasins") })
                    list.stores.forEach { st ->
                        FilterChip(st in stores, {
                            stores = if (st in stores) stores - st else stores + st
                            if (stores.size == list.stores.size) stores = emptySet()
                        }, label = { Text(st) })
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quantité", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                FilledTonalIconButton(onClick = {
                    val n = qty.toIntOrNull() ?: 1
                    qty = if (n <= 1) "" else (n - 1).toString()
                }) { Text("−", fontSize = 20.sp) }
                OutlinedTextField(qty, { qty = it }, singleLine = true, modifier = Modifier.width(96.dp), placeholder = { Text("—") })
                FilledTonalIconButton(onClick = { qty = ((qty.toIntOrNull() ?: if (qty.isBlank()) 1 else 0) + 1).toString() }) {
                    Text("+", fontSize = 20.sp)
                }
            }

            OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                price, { price = it }, label = { Text("Prix (€, pour 1)") }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (photo.isNotBlank()) PhotoThumb(photo, 64)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
                            val f = File(dir, "photo.jpg")
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                            pendingPhoto = uri
                            camera.launch(uri)
                        }) { Text("Photo") }
                        OutlinedButton(onClick = {
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Text("Galerie") }
                    }
                    if (photo.isNotBlank()) TextButton(onClick = { photo = "" }) { Text("Retirer la photo") }
                }
            }

            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Achat récurrent", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Switch(checked = recur, onCheckedChange = { recur = it })
                    }
                    if (recur) {
                        PeriodPicker(days) { days = it }
                        val fmt = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
                        val start = if (item.recurDays == 0 && item.recurFrom + days <= today()) today() else item.recurFrom
                        val next = LocalDate.ofEpochDay(start + days)
                        Text(
                            "Compté depuis son inscription sur la liste (" + LocalDate.ofEpochDay(start).format(fmt) + "). " +
                                "Il revient non coché le " + next.format(fmt) + ", même si tu n'as pas nettoyé la liste.",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val others = d.visibleLists.filter { it.id != item.listId }
            if (others.isNotEmpty()) {
                Text("Transférer vers", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    others.forEach { l ->
                        OutlinedButton(onClick = {
                            Ops.saveItem(current())
                            Ops.transfer(item.id, l.id)
                            onDismiss()
                        }) { Text(l.name, color = listColor(l)) }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Supprimer", color = MaterialTheme.colorScheme.error)
                }
                Button(enabled = !busy, onClick = {
                    busy = true
                    val c = current()
                    Ops.saveItem(c)
                    val np = parsePrice(price)
                    if (np != oldPrice) Ops.setPrice(c.listId, c.name, np)
                    onDismiss()
                }, modifier = Modifier.weight(2f).height(48.dp)) { Text("Enregistrer") }
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « ${short(item.name)} » ?") },
        confirmButton = {
            TextButton(onClick = { Ops.deleteItem(item.id); confirmDelete = false; onDismiss() }) {
                Text("Supprimer", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}

fun parsePrice(s: String): Double? = s.trim().replace(",", ".").replace("€", "").trim().toDoubleOrNull()
fun formatPrice(v: Double): String = String.format(Locale.FRENCH, "%.2f", v)

/** Réduit la photo (1280 px max), la remet droite et l'enregistre ; retourne son nom. */
private fun savePhoto(ctx: Context, uri: Uri): String? = runCatching {
    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    var sample = 1
    while (maxOf(opts.outWidth, opts.outHeight) / sample > 2560) sample *= 2
    var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    val rot = when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    val scale = 1280f / maxOf(bmp.width, bmp.height)
    val m = Matrix().apply {
        if (scale < 1f) postScale(scale, scale)
        if (rot != 0f) postRotate(rot)
    }
    bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
    val name = newId() + ".jpg"
    Store.addLocalPhoto(name, out.toByteArray())
    name
}.getOrNull()

@Composable
fun PhotoThumb(name: String, size: Int) {
    var img by remember(name) { mutableStateOf<ImageBitmap?>(null) }
    var big by remember { mutableStateOf(false) }
    LaunchedEffect(name) {
        img = withContext(Dispatchers.IO) {
            Store.photo(name)?.let { f -> BitmapFactory.decodeFile(f.path)?.asImageBitmap() }
        }
    }
    val i = img
    if (i != null) {
        Image(
            i, "Photo", contentScale = ContentScale.Crop,
            modifier = Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).clickable { big = true },
        )
        if (big) AlertDialog(
            onDismissRequest = { big = false },
            text = { Image(i, "Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { big = false }) { Text("Fermer") } },
        )
    } else {
        Spacer(Modifier.size(size.dp))
    }
}
