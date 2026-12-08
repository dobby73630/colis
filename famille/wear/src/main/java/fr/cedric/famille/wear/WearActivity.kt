package fr.cedric.famille.wear

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Colors
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.SyncState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private val Accent = Color(0xFF7FD3A6)
private val ChipBg = Color(0xFF1E2420)

class WearActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.deviceKind = "watch"
        Store.appVersion = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "" }.getOrDefault("")
        Store.init(this)
        WatchLink.attach(this)
        lifecycleScope.launch { fetchAuth(this@WearActivity); WatchLink.fetchData(this@WearActivity) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val job = Store.startLive()
                try { awaitCancellation() } finally { job.cancel() }
            }
        }
        setContent {
            MaterialTheme(colors = Colors(primary = Accent, onPrimary = Color.Black)) { WearApp() }
        }
    }
}

/** Récupère la connexion Dropbox déjà envoyée par le téléphone. */
suspend fun fetchAuth(ctx: Context): Boolean = runCatching {
    val items = Wearable.getDataClient(ctx).getDataItems(Uri.parse("wear://*/famille/auth")).await()
    var ok = false
    for (it in items) {
        val m = DataMapItem.fromDataItem(it).dataMap
        applyAuth(m.getString("appKey") ?: "", m.getString("refresh") ?: "", m.getString("me") ?: "")
        ok = true
    }
    items.release()
    ok
}.getOrDefault(false)

fun applyAuth(appKey: String, refresh: String, me: String) {
    if (appKey.isBlank() || refresh.isBlank()) return
    if (Store.dropbox.appKey != appKey || Store.dropbox.refreshToken != refresh) Store.importConnection(appKey, refresh)
    if (me.isNotBlank()) Store.me = me
}

private fun vibrate(ctx: Context) {
    runCatching {
        ctx.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
    }
}

@Composable
fun WearApp() {
    val nav = rememberSwipeDismissableNavController()
    SwipeDismissableNavHost(navController = nav, startDestination = "lists") {
        composable("lists") {
            ListsScreen(onOpen = { id ->
                val l = Store.data.value.list(id)
                if (l != null && l.hasSubStores) nav.navigate("stores/$id") else nav.navigate("list/$id/-")
            })
        }
        composable("stores/{id}") { e ->
            val id = e.arguments?.getString("id") ?: ""
            StoresScreen(id, onOpen = { st -> nav.navigate("list/$id/" + android.net.Uri.encode(st ?: "-")) })
        }
        composable("list/{id}/{store}") { e ->
            val st = e.arguments?.getString("store")?.let { android.net.Uri.decode(it) }?.takeIf { it != "-" }
            ItemsScreen(e.arguments?.getString("id") ?: "", st)
        }
    }
}

@Composable
private fun ListsScreen(onOpen: (String) -> Unit) {
    val d by Store.data.collectAsState()
    val st by Store.syncState.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val state = rememberScalingLazyListState()
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(state) }) {
        ScalingLazyColumn(Modifier.fillMaxSize(), state = state) {
            item { ListHeader { Text("Listes", color = Accent, fontWeight = FontWeight.Bold) } }
            if (st == SyncState.OFF) {
                item {
                    Text(
                        "Ouvre l'appli Famille sur le téléphone : la connexion arrive toute seule.",
                        textAlign = TextAlign.Center, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                item {
                    Chip(
                        onClick = { checking = true; scope.launch { fetchAuth(ctx); checking = false } },
                        label = { Text(if (checking) "Recherche…" else "Réessayer") },
                        colors = ChipDefaults.primaryChipColors(),
                    )
                }
            }
            items(d.visibleLists, key = { it.id }) { l ->
                val left = d.itemsOf(l.id).count { !it.checked }
                Chip(
                    onClick = { onOpen(l.id) },
                    label = { Text(l.name, fontWeight = FontWeight.SemiBold) },
                    secondaryLabel = { Text(if (left == 0) "Rien à acheter" else "$left restant" + if (left > 1) "s" else "") },
                    colors = ChipDefaults.chipColors(backgroundColor = ChipBg),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Text(
                    when (st) {
                        SyncState.SYNCING -> "Synchronisation…"
                        SyncState.ERROR -> "Hors réseau · coches gardées"
                        SyncState.IDLE -> "Synchronisé"
                        SyncState.OFF -> ""
                    },
                    fontSize = 11.sp, color = Color(0xFFB9C0BA),
                )
            }
        }
    }
}

/** Liste à plusieurs magasins : « Tous » ou une sous-liste (Satoriz, Biocoop…). */
@Composable
private fun StoresScreen(listId: String, onOpen: (String?) -> Unit) {
    val d by Store.data.collectAsState()
    val list = d.list(listId) ?: return
    val state = rememberScalingLazyListState()
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(state) }) {
        ScalingLazyColumn(Modifier.fillMaxSize(), state = state) {
            item { ListHeader { Text(list.name, color = Accent, fontWeight = FontWeight.Bold) } }
            items((listOf<String?>(null) + list.stores)) { st ->
                val left = d.itemsOf(listId).count { !it.checked && it.inStore(st) }
                Chip(
                    onClick = { onOpen(st) },
                    label = { Text(st ?: "Tous les magasins", fontWeight = FontWeight.SemiBold) },
                    secondaryLabel = { Text(if (left == 0) "Rien à acheter" else "$left restant" + if (left > 1) "s" else "") },
                    colors = ChipDefaults.chipColors(backgroundColor = ChipBg),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ItemsScreen(listId: String, store: String?) {
    val d by Store.data.collectAsState()
    val ctx = LocalContext.current
    val list = d.list(listId) ?: return
    val items = d.itemsOf(listId).filter { it.inStore(store) }
    val order = list.rayonsFor(store)
    val open = items.filter { !it.checked }
        .sortedWith(compareBy({ order.indexOf(it.rayon).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { d.productOrder(listId, it.name) }, { it.createdAt }))
    val done = items.filter { it.checked }.sortedByDescending { it.checkedAt }
    val state = rememberScalingLazyListState()
    // ajout à la voix : « œufs, tofu et pain »
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        val txt = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@rememberLauncherForActivityResult
        txt.split(Regex(",|;| et | puis ")).map { it.trim() }.filter { it.isNotEmpty() }
            .forEach { Ops.addItem(listId, it, stores = listOfNotNull(store)) }
        vibrate(ctx)
    }
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(state) }) {
        ScalingLazyColumn(Modifier.fillMaxSize(), state = state) {
            item {
                ListHeader {
                    Text("${store ?: list.name} · ${open.size} restant" + if (open.size > 1) "s" else "", color = Accent, fontWeight = FontWeight.Bold)
                }
            }
            item {
                Chip(
                    onClick = {
                        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Articles à ajouter")
                        runCatching { voice.launch(i) }
                    },
                    label = { Text("Ajouter à la voix") },
                    secondaryLabel = { Text("« œufs, tofu et pain »") },
                    colors = ChipDefaults.primaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (open.isEmpty() && done.isEmpty()) item { Text("Liste vide", color = Color(0xFFB9C0BA)) }
            items(open, key = { it.id }) { it ->
                val note = it.note
                val sec: (@Composable RowScope.() -> Unit)? =
                    if (note.isNotBlank()) { { Text(note, maxLines = 1) } } else null
                Chip(
                    onClick = { vibrate(ctx); Ops.toggle(it.id) },
                    label = { Text(it.name + (if (it.qty.isNotBlank()) " · " + (if (it.qty.all { c -> c.isDigit() }) "x${it.qty}" else it.qty) else ""), maxLines = 2) },
                    secondaryLabel = sec,
                    icon = { Box(Modifier.size(22.dp).clip(CircleShape).background(Accent).padding(2.dp).clip(CircleShape).background(ChipBg)) },
                    colors = ChipDefaults.chipColors(backgroundColor = ChipBg),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            items(done, key = { "d" + it.id }) { it ->
                Chip(
                    onClick = { vibrate(ctx); Ops.toggle(it.id) },
                    label = { Text(it.name, textDecoration = TextDecoration.LineThrough, color = Color(0xFF8A918B)) },
                    icon = {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                            Text("✓", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    },
                    colors = ChipDefaults.chipColors(backgroundColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
