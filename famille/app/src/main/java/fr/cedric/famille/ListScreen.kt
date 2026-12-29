package fr.cedric.famille

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Item
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.ShopList
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.periodLabel
import fr.cedric.famille.core.euros

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListScreen(listId: String, onBack: () -> Unit, onRayons: (String?) -> Unit = {}) {
    val d by Store.data.collectAsState()
    val dist by Distances.results.collectAsState()
    val distErr by Distances.errors.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = d.list(listId) ?: run { onBack(); return }
    val color = listColor(list)
    val header = listHeaderColor(list)
    // TextFieldValue : permet de vider vraiment le champ, même si le clavier a un mot « en cours »
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    val input = field.text
    var menu by remember { mutableStateOf(false) }
    var editList by remember { mutableStateOf(false) }
    var editRayons by remember { mutableStateOf(false) }
    var editStores by remember { mutableStateOf(false) }
    var confirmClean by remember { mutableStateOf(false) }
    var sheetItem by remember { mutableStateOf<Item?>(null) }
    // sous-liste affichée (null = tous les magasins de la liste)
    var tab by rememberSaveable(listId) { mutableStateOf<String?>(null) }
    var priceFor by remember { mutableStateOf<Item?>(null) }
    var shopMode by rememberSaveable { mutableStateOf(false) }
    var scanMsg by remember { mutableStateOf("") }
    val snack = remember { androidx.compose.material3.SnackbarHostState() }
    val undo by Store.undo.collectAsState()
    androidx.compose.runtime.LaunchedEffect(undo) {
        val u = undo ?: return@LaunchedEffect
        val r = snack.showSnackbar(u.label, actionLabel = "Annuler", duration = androidx.compose.material3.SnackbarDuration.Long)
        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) Ops.undo() else if (Store.undo.value == u) Store.undo.value = null
    }
    // mode courses : l'écran reste allumé
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(shopMode) {
        view.keepScreenOn = shopMode
        onDispose { view.keepScreenOn = false }
    }
    var scanUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var liveScan by rememberSaveable(listId) { mutableStateOf(false) }
    if (liveScan) {
        // plein écran dans l'appli (et non une fenêtre à part) : respecte les barres du téléphone
        androidx.activity.compose.BackHandler { liveScan = false }
        LiveScanScreen(listId, tab, onClose = { liveScan = false })
        return
    }
    var unknownCode by remember { mutableStateOf<Pair<String, android.net.Uri>?>(null) }
    val scanCam = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok ->
        val u = scanUri
        if (ok && u != null) scope.launch {
            scanMsg = "Lecture du code-barres…"
            try {
                val code = Scan.read(ctx, u)
                if (code == null) { scanMsg = "Aucun code-barres lu : prends-le de plus près, bien net."; return@launch }
                // produit déjà scanné : ajout immédiat, même sans réseau
                val known = Store.data.value.byBarcode(code)
                if (known != null) {
                    Ops.addItem(listId, known.name, stores = listOfNotNull(tab))
                    if (known.listId != listId) Ops.saveScanned(listId, known.name, code, known.thumb, known.nutri)
                    scanMsg = "Ajouté : ${known.name}"
                    return@launch
                }
                val p = Scan.lookup(code)
                if (p == null) { unknownCode = code to u; scanMsg = ""; return@launch }
                Ops.addItem(listId, p.label, stores = listOfNotNull(tab))
                val th = Scan.savePhoto(p.imageUrl) ?: Scan.thumbFromShot(ctx, u)
                Ops.saveScanned(listId, p.label, code, th ?: "", p.nutri)
                scanMsg = "Ajouté : ${p.label}" + if (p.nutri.isNotBlank()) " (Nutri-Score ${p.nutri})" else ""
            } catch (e: Exception) { scanMsg = "Échec : ${e.message}" }
        }
    }
    if (tab != null && tab !in list.stores) tab = null

    val all = d.itemsOf(listId)
    val items = all.filter { it.inStore(tab) }
    val open = items.filter { !it.checked }
    val done = items.filter { it.checked }.sortedByDescending { it.checkedAt }
    val ray = list.rayonsFor(tab)
    val order = ray + open.map { it.rayon }.filter { it !in ray }.distinct()
    val groups = order.mapNotNull { r ->
        open.filter { it.rayon == r }
            .sortedWith(compareBy({ d.productOrder(listId, it.name) }, { it.createdAt }))
            .takeIf { it.isNotEmpty() }?.let { r to it }
    }
    val suggestions = Ops.suggestions(d, list, input)

    fun add(text: String) {
        if (text.isBlank()) return
        // plusieurs lignes collées (liste FamilyWall…) : import article par article
        if (text.trim().lines().count { it.isNotBlank() } > 1) {
            SharedImport.text.value = text
            field = androidx.compose.ui.text.input.TextFieldValue("")
            return
        }
        Ops.addItem(listId, text, stores = listOfNotNull(tab))
        field = androidx.compose.ui.text.input.TextFieldValue("", selection = androidx.compose.ui.text.TextRange.Zero, composition = null)
    }

    fun tick(it: Item) {
        Ops.toggle(it.id, tab)
        priceFor = if (!it.checked && !list.isTodo) it else if (priceFor?.id == it.id) null else priceFor
    }

    // budget : prix connus × quantité
    fun cost(its: List<Item>) = its.sumOf { (d.priceOf(listId, it.name, tab ?: it.stores.singleOrNull()) ?: 0.0) * Ops.qtyCount(it.qty) }
    val spent = cost(done)
    val left = cost(open)
    val noPrice = open.count { d.priceOf(listId, it.name, tab ?: it.stores.singleOrNull()) == null }
    var showBasket by remember { mutableStateOf(false) }
    val bprefs = remember { ctx.getSharedPreferences("panier", android.content.Context.MODE_PRIVATE) }
    var basketBudget by remember(listId) { mutableStateOf(bprefs.getFloat("b_$listId", 0f).toDouble()) }
    if (showBasket) BasketSheet(d, list, open, done, basketBudget,
        onBudget = { v -> basketBudget = v; bprefs.edit().putFloat("b_$listId", v.toFloat()).apply() },
        onClose = { showBasket = false })

    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(snack) },
        topBar = {
            Column(Modifier.background(header).statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour", tint = Color.White) }
                    Text(list.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!list.isTodo) Text(
                        "Scanner", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.2f))
                            .clickable { liveScan = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu", tint = Color.White) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val n = all.count { it.checked }
                            DropdownMenuItem(
                                text = { Text(if (n > 0) "Nettoyer les articles cochés ($n)" else "Nettoyer (rien de coché)") },
                                enabled = n > 0,
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                onClick = { menu = false; confirmClean = true },
                            )
                            HorizontalDivider()
                            if (!list.isTodo) {
                                DropdownMenuItem(
                                    text = { Text(if (shopMode) "Quitter le mode courses" else "Mode courses (écran allumé, gros texte)") },
                                    onClick = { menu = false; shopMode = !shopMode },
                                )
                                DropdownMenuItem(text = { Text("Scan continu (façon caisse)") }, onClick = { menu = false; liveScan = true })
                                DropdownMenuItem(text = { Text("Scanner avec une photo") }, onClick = {
                                    menu = false
                                    val f = java.io.File(java.io.File(ctx.cacheDir, "camera").apply { mkdirs() }, "code.jpg")
                                    val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                                    scanUri = u
                                    scanCam.launch(u)
                                })
                            }
                            DropdownMenuItem(text = { Text("Modifier la liste") }, onClick = { menu = false; editList = true })
                            if (!list.isTodo) {
                                DropdownMenuItem(text = { Text("Magasins et adresses") }, onClick = { menu = false; editStores = true })
                                DropdownMenuItem(text = { Text("Ordre des rayons et des produits") }, onClick = { menu = false; onRayons(tab) })
                            }
                        }
                    }
                }
                val ds = dist[listId].orEmpty().filter { tab == null || it.brand == tab }
                val err = distErr[listId]
                if (list.stores.isNotEmpty()) Row(
                    Modifier.padding(start = 12.dp, end = 8.dp).clickable {
                        val target = ds.firstOrNull()
                        if (target != null) openWaze(ctx, target)
                        else scope.launch { Distances.refresh(ctx, Store.data.value.visibleLists, force = true) }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.LocationOn, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        when {
                            ds.isNotEmpty() -> "▶ " + ds.joinToString("  ·  ") { if (it == ds.first()) it.label else String.format(java.util.Locale.FRENCH, "%s %.0f km", it.brand, it.km) }
                            !Distances.hasPermission(ctx) -> "Distance : autorise la localisation (écran d'accueil)"
                            err != null -> "Distance indisponible ($err) · toucher pour réessayer"
                            else -> "Calcul de la distance…"
                        },
                        color = Color.White, fontSize = 13.sp, maxLines = 2,
                    )
                }
                if (!list.isTodo && (open.isNotEmpty() || done.isNotEmpty())) {
                    val over = basketBudget > 0 && spent + left > basketBudget
                    Text(
                        (if (spent > 0 || left > 0) "Pris ${euros(spent)} · Reste ${euros(left)}" else "Panier") +
                            (if (noPrice > 0) " · $noPrice sans prix" else "") +
                            (if (basketBudget > 0) " / ${euros(basketBudget)}" + (if (over) " ⚠" else "") else "") + "  ›",
                        color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 12.dp, top = 4.dp).clip(RoundedCornerShape(6.dp))
                            .clickable { showBasket = true }.padding(vertical = 2.dp, horizontal = 2.dp),
                    )
                }
                if (list.hasSubStores) {
                    Row(
                        Modifier.padding(start = 8.dp, top = 8.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (listOf<String?>(null) + list.stores).forEach { st ->
                            val sel = tab == st
                            val n = all.count { !it.checked && it.inStore(st) }
                            Text(
                                (st ?: "Tous") + " ($n)",
                                color = if (sel) header else Color.White,
                                fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                                modifier = Modifier.clip(RoundedCornerShape(18.dp))
                                    .background(if (sel) Color.White else Color.White.copy(alpha = 0.18f))
                                    .clickable { tab = st }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            priceFor?.let { pf ->
                PriceBar(pf.name, d.priceOf(listId, pf.name, tab ?: pf.stores.singleOrNull()),
                    onSave = { p -> Ops.setPrice(listId, pf.name, p, tab ?: pf.stores.singleOrNull()); priceFor = null },
                    onClose = { priceFor = null })
            }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        ) {
            if (scanMsg.isNotBlank()) item {
                Text(scanMsg, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp).clickable { scanMsg = "" })
            }
            if (!shopMode) item {
                OutlinedTextField(
                    value = field, onValueChange = { field = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(when {
                            list.isTodo -> "Ajouter une tâche"
                            tab != null -> "Ajouter (seulement chez $tab)"
                            list.hasSubStores -> "Ajouter (dans tous les magasins)"
                            else -> "Ajouter un article"
                        })
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add(input) }),
                    trailingIcon = { IconButton(onClick = { add(input) }, enabled = input.isNotBlank()) { Icon(Icons.Default.Add, "Ajouter") } },
                )
                val scanned = Ops.scannedProducts(d, listId)
                if (scanned.isNotEmpty() && input.isBlank()) {
                    Text("Mes produits scannés", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        items(scanned, key = { it.key }) { h ->
                            val inList = open.any { fr.cedric.famille.core.norm(it.name) == fr.cedric.famille.core.norm(h.name) }
                            ScannedTile(h, inList, onClick = { add(h.name) })
                        }
                    }
                }
                if (suggestions.isNotEmpty()) {
                    if (input.isBlank()) Text("Souvent achetés", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { s ->
                            SuggestionChip(onClick = { add(s) }, label = { Text(s) })
                        }
                    }
                }
            }
            if (open.isEmpty() && done.isEmpty()) item {
                Text(
                    "Liste vide.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            groups.forEach { (rayon, its) ->
                if (!list.isTodo && rayon.isNotBlank()) item(key = "h_$rayon") { SectionTitle(rayon) }
                else item(key = "h_$rayon") { Spacer(Modifier.height(12.dp)) }
                item(key = "g_$rayon") {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(14.dp)),
                    ) {
                        its.forEachIndexed { i, it ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            ItemRow(it, color, showStores = list.hasSubStores && tab == null,
                                price = d.priceOf(listId, it.name, tab ?: it.stores.singleOrNull()), big = shopMode,
                                who = if (list.isTodo && it.who.isNotBlank()) d.memberName(it.who) else null,
                                thumb = d.thumbOf(listId, it.name),
                                onClick = { tick(it) }, onLong = { sheetItem = it })
                        }
                    }
                }
            }
            if (done.isNotEmpty()) {
                item(key = "h_done") { SectionTitle("Cochés (${done.size})") }
                item(key = "g_done") {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        done.forEach { ItemRow(it, color, showStores = false, price = d.priceOf(listId, it.name, tab ?: it.stores.singleOrNull()), onClick = { tick(it) }, onLong = { sheetItem = it }) }
                    }
                }
            }
            item {
                Text(
                    "Appui : cocher · appui long : modifier, magasins, transférer, supprimer · ⋮ : nettoyer",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp).navigationBarsPadding(),
                )
            }
        }
    }

    unknownCode?.let { (code, uri) ->
        var nm by remember(code) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { unknownCode = null },
            title = { Text("Produit inconnu") },
            text = {
                Column {
                    Text("Le code $code n'est pas dans Open Food Facts. Donne-lui un nom : il sera reconnu au prochain scan.", fontSize = 13.sp)
                    OutlinedTextField(nm, { nm = it }, singleLine = true, placeholder = { Text("Nom du produit") }, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = nm.isNotBlank(), onClick = {
                    val n = nm.trim().replaceFirstChar { it.uppercase() }
                    unknownCode = null
                    Ops.addItem(listId, n, stores = listOfNotNull(tab))
                    scope.launch { Ops.saveScanned(listId, n, code, Scan.thumbFromShot(ctx, uri) ?: "", "") }
                    scanMsg = "Ajouté : $n"
                }) { Text("Ajouter") }
            },
            dismissButton = { TextButton(onClick = { unknownCode = null }) { Text("Annuler") } },
        )
    }
    if (confirmClean) AlertDialog(
        onDismissRequest = { confirmClean = false },
        title = { Text("Nettoyer la liste ?") },
        text = {
            val n = all.count { it.checked }
            val rec = all.count { it.checked && it.recurDays > 0 }
            Text("$n article${if (n > 1) "s" else ""} coché${if (n > 1) "s" else ""} retiré${if (n > 1) "s" else ""}" +
                (if (list.hasSubStores) " de tous les magasins" else "") + "." +
                if (rec > 0) " Les $rec récurrent${if (rec > 1) "s" else ""} reviendront automatiquement." else "")
        },
        confirmButton = { TextButton(onClick = { Ops.clean(listId); confirmClean = false }) { Text("Nettoyer") } },
        dismissButton = { TextButton(onClick = { confirmClean = false }) { Text("Annuler") } },
    )
    if (editList) ListEditDialog(list, isNew = false, onDismiss = { editList = false }, onDeleted = onBack)
    if (editRayons) RayonsDialog(list, onDismiss = { editRayons = false })
    if (editStores) StoresDialog(list, onDismiss = { editStores = false })
    sheetItem?.let { si ->
        val fresh = d.items.firstOrNull { it.id == si.id } ?: si
        ItemSheet(fresh, d, onDismiss = { sheetItem = null })
    }
}

/** Vignette d'un produit scanné : un appui l'ajoute à la liste. */
@Composable
private fun ScannedTile(h: fr.cedric.famille.core.Hist, inList: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(12.dp))
            .background(if (inList) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            if (h.thumb.isNotBlank()) PhotoThumb(h.thumb, 56) else Text(h.name.take(1), fontWeight = FontWeight.Bold)
            if (inList) Icon(Icons.Default.Check, "Déjà dans la liste", tint = Color.White,
                modifier = Modifier.align(Alignment.TopStart).size(18.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.primary).padding(2.dp))
            if (h.nutri.isNotBlank()) Text(h.nutri, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).clip(RoundedCornerShape(4.dp)).background(nutriColor(h.nutri)).padding(horizontal = 4.dp))
        }
        Text(h.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

fun nutriColor(n: String) = when (n.uppercase()) {
    "A" -> Color(0xFF038141); "B" -> Color(0xFF85BB2F); "C" -> Color(0xFFE6A700); "D" -> Color(0xFFEE8100); else -> Color(0xFFE63E11)
}

/** Saisie rapide du prix après avoir coché un article. */
@Composable
private fun PriceBar(name: String, known: Double?, onSave: (Double?) -> Unit, onClose: () -> Unit) {
    var txt by remember(name) { mutableStateOf(known?.let { formatPrice(it) } ?: "") }
    androidx.compose.material3.Surface(tonalElevation = 6.dp, shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Prix de $name", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
            OutlinedTextField(
                txt, { txt = it }, singleLine = true, modifier = Modifier.width(110.dp),
                suffix = { Text("€") },
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(parsePrice(txt)) }),
            )
            TextButton(onClick = { onSave(parsePrice(txt)) }) { Text("OK") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Fermer") }
        }
    }
}

/** Ouvre Waze (ou le navigateur s'il n'est pas installé) pour aller au magasin. */
fun openWaze(ctx: android.content.Context, s: StoreDist) {
    val url = String.format(java.util.Locale.US, "https://waze.com/ul?ll=%.6f,%.6f&navigate=yes", s.lat, s.lon)
    val waze = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).setPackage("com.waze")
    try {
        ctx.startActivity(waze)
    } catch (e: android.content.ActivityNotFoundException) {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }
}

@Composable
private fun SectionTitle(t: String) {
    Text(
        t.uppercase(), fontSize = 12.sp, letterSpacing = 0.8.sp, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemRow(it: Item, color: Color, showStores: Boolean, price: Double?, onClick: () -> Unit, onLong: () -> Unit,
                    big: Boolean = false, who: String? = null, thumb: String = "") {
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (big) 68.dp else 52.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (it.checked) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.background, modifier = Modifier.size(16.dp))
            }
        } else {
            Box(Modifier.size(24.dp).clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                short(it.name), maxLines = 2, fontSize = if (big) 22.sp else 15.sp, fontWeight = if (it.checked) FontWeight.Normal else FontWeight.Medium,
                color = if (it.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (it.checked) TextDecoration.LineThrough else null,
            )
            val sub = listOfNotNull(
                it.qty.takeIf { q -> q.isNotBlank() }?.let { q -> if (q.all { c -> c.isDigit() }) "x$q" else q },
                it.note.takeIf { n -> n.isNotBlank() },
                if (showStores && it.stores.isNotEmpty()) it.stores.joinToString(", ") else null,
                who?.let { w -> "pour $w" },
                if (it.recurDays > 0) periodLabel(it.recurDays) else null,
            ).joinToString(" · ")
            if (sub.isNotBlank() && !it.checked) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (price != null) Text(
            String.format(java.util.Locale.FRENCH, "%.2f €", price * Ops.qtyCount(it.qty)),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp),
        )
        if (it.photo.isNotBlank()) PhotoThumb(it.photo, 36)
        else if (thumb.isNotBlank()) PhotoThumb(thumb, 36)
        if (it.recurDays > 0) Icon(Icons.Default.Refresh, "Récurrent", tint = color, modifier = Modifier.padding(start = 6.dp).size(18.dp))
    }
}

/** Ordre des rayons de la liste, pour suivre le parcours dans le magasin. */
@Composable
private fun RayonsDialog(list: ShopList, onDismiss: () -> Unit) {
    val rayons = remember { mutableStateListOf<String>().apply { addAll(list.rayons) } }
    var newRayon by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ordre des rayons") },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(rayons.size) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(rayons[i], modifier = Modifier.weight(1f))
                        IconButton(onClick = { if (i > 0) { val r = rayons.removeAt(i); rayons.add(i - 1, r) } }, enabled = i > 0) {
                            Icon(Icons.Default.KeyboardArrowUp, "Monter")
                        }
                        IconButton(onClick = { if (i < rayons.size - 1) { val r = rayons.removeAt(i); rayons.add(i + 1, r) } }, enabled = i < rayons.size - 1) {
                            Icon(Icons.Default.KeyboardArrowDown, "Descendre")
                        }
                        IconButton(onClick = { rayons.removeAt(i) }) { Icon(Icons.Default.Close, "Retirer") }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newRayon, { newRayon = it }, placeholder = { Text("Nouveau rayon") }, singleLine = true, modifier = Modifier.weight(1f))
                        IconButton(onClick = { if (newRayon.isNotBlank()) { rayons.add(newRayon.trim()); newRayon = "" } }) {
                            Icon(Icons.Default.Add, "Ajouter")
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { Ops.saveList(list.copy(rayons = rayons.toList())); onDismiss() }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
