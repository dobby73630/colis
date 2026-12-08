package fr.cedric.famille

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.cedric.famille.core.Store
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var startTab = "lists"
    private var startList: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
        val t = intent?.getStringExtra("tab") ?: ""
        if (t == "agenda") startTab = "agenda"
        if (t.startsWith("lists:")) startList = t.removePrefix("lists:")
        handleShare(intent)
        // synchro en direct tant que l'appli est à l'écran
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val job = Store.startLive()
                try { kotlinx.coroutines.awaitCancellation() } finally { job.cancel() }
            }
        }
        setContent { FamilleTheme { Root(startTab, startList) } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Liste partagée depuis une autre appli (FamilyWall…) : « Partager › Famille ». */
    private fun handleShare(i: android.content.Intent?) {
        if (i?.action == android.content.Intent.ACTION_SEND && i.type?.startsWith("text/") == true) {
            i.getStringExtra(android.content.Intent.EXTRA_TEXT)?.let { SharedImport.text.value = it }
        }
    }
}

sealed interface Nav {
    data object Home : Nav
    data class ListN(val id: String) : Nav
    data object Settings : Nav
    data object Recurring : Nav
    data object Products : Nav
    data object Budget : Nav
    data object Meals : Nav
    data object Status : Nav
    data class Rayons(val listId: String?, val store: String?, val back: Nav) : Nav
}

@Composable
fun Root(startTab: String, startList: String? = null) {
    var nav by remember { mutableStateOf<Nav>(if (startList != null) Nav.ListN(startList) else Nav.Home) }
    var tab by rememberSaveable { mutableStateOf(startTab) }
    var needSetup by remember { mutableStateOf(Store.me.isBlank()) }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val shared by SharedImport.text.collectAsState()
    shared?.let { txt -> ImportTextDialog(txt, onDone = { listId ->
        SharedImport.text.value = null
        if (listId != null && !needSetup) nav = Nav.ListN(listId)
    }) }

    if (needSetup) {
        SetupScreen(onDone = { needSetup = false })
        return
    }

    BackHandler(enabled = nav != Nav.Home) {
        nav = when (val n = nav) {
            is Nav.Rayons -> n.back
            Nav.Products, Nav.Status -> Nav.Settings
            else -> Nav.Home
        }
    }

    when (val n = nav) {
        is Nav.ListN -> ListScreen(n.id, onBack = { nav = Nav.Home }, onRayons = { st -> nav = Nav.Rayons(n.id, st, n) })
        is Nav.Rayons -> RayonsScreen(n.listId, n.store, onBack = { nav = n.back })
        Nav.Settings -> SettingsScreen(onBack = { nav = Nav.Home }, onProducts = { nav = Nav.Products }, onStatus = { nav = Nav.Status },
            onRayons = { nav = Nav.Rayons(null, null, Nav.Settings) })
        Nav.Recurring -> RecurringScreen(onBack = { nav = Nav.Home })
        Nav.Products -> ProductsScreen(onBack = { nav = Nav.Settings })
        Nav.Budget -> BudgetScreen(onBack = { nav = Nav.Home })
        Nav.Meals -> MealsScreen(onBack = { nav = Nav.Home })
        Nav.Status -> StatusScreen(onBack = { nav = Nav.Settings })
        Nav.Home -> Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == "lists", onClick = { tab = "lists" },
                        icon = { Icon(Icons.Default.List, null) }, label = { Text("Listes") },
                    )
                    NavigationBarItem(
                        selected = tab == "agenda", onClick = { tab = "agenda" },
                        icon = { Icon(Icons.Default.DateRange, null) }, label = { Text("Agenda") },
                    )
                    NavigationBarItem(
                        selected = tab == "tickets", onClick = { tab = "tickets" },
                        icon = { Icon(Icons.Default.Create, null) }, label = { Text("Tickets") },
                    )
                }
            },
        ) { pad ->
            val m = Modifier.padding(pad)
            when (tab) {
                "lists" -> HomeScreen(m, onOpen = { nav = Nav.ListN(it) }, onSettings = { nav = Nav.Settings },
                    onRecurring = { nav = Nav.Recurring }, onBudget = { nav = Nav.Budget }, onMeals = { nav = Nav.Meals })
                "tickets" -> ReceiptScreen(m)
                else -> AgendaScreen(m, onSettings = { nav = Nav.Settings })
            }
        }
    }
}
