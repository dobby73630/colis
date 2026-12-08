package fr.cedric.famille

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onProducts: () -> Unit, onStatus: () -> Unit = {}, onRayons: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val d by Store.data.collectAsState()
    val theme by Store.themeFlow.collectAsState()
    val syncState by Store.syncState.collectAsState()
    val lastSync by Store.lastSync.collectAsState()
    var appKey by remember { mutableStateOf(Store.dropbox.appKey) }
    var code by remember { mutableStateOf("") }
    var shareIn by remember { mutableStateOf("") }
    var authOpened by remember { mutableStateOf(false) }
    var me by remember { mutableStateOf(Store.me) }
    var names by remember { mutableStateOf(d.members.associate { it.id to it.name }) }
    var connected by remember { mutableStateOf(Store.connected) }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
            Text("Réglages", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        }

        Section("Thème") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto" to "Automatique", "light" to "Clair", "dark" to "Sombre").forEach { (k, v) ->
                    FilterChip(theme == k, { Store.setThemeMode(k) }, label = { Text(v) })
                }
            }
        }

        Section("Ordre des rayons") {
            Text("Pour chaque liste et chaque magasin (Satoriz, Biocoop…), range les rayons dans l'ordre de ton parcours, " +
                "et les produits dans l'ordre où tu les trouves dans chaque rayon.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onRayons) { Text("Organiser les rayons") }
        }

        Section("Synchro et sauvegardes") {
            Text("Dernière synchro de chaque téléphone et de la montre, et restauration d'une sauvegarde.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onStatus) { Text("État de la synchro / Restaurer") }
        }

        Section("Rappel près d'un magasin") {
            var geoOn by remember { mutableStateOf(Geo.enabled(ctx)) }
            var bg by remember { mutableStateOf(Geo.hasBackground(ctx)) }
            val bgPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
                bg = Geo.hasBackground(ctx)
                if (bg) Geo.register(ctx)
            }
            Text("Une notification quand tu passes près d'un magasin où il reste des articles à prendre, seulement s'il est ouvert " +
                "(horaires du magasin, sinon lun-sam 8h30-20h et dim 9h-12h30). Au plus une fois toutes les 3 h par magasin.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Activé", modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(geoOn, { geoOn = it; Geo.setEnabled(ctx, it); if (it) Geo.register(ctx) })
            }
            if (geoOn && !bg && android.os.Build.VERSION.SDK_INT >= 29) {
                Text("Il faut autoriser la position « Toujours » (appli fermée).", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { bgPerm.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Autoriser la position en permanence") }
            }
        }

        Section("Widget de l'écran d'accueil") {
            var wl by remember { mutableStateOf(ListWidget.listId(ctx)) }
            Text("Ajoute le widget « Famille » depuis l'écran d'accueil (appui long › Widgets). Liste affichée :",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                d.visibleLists.forEach { l -> FilterChip(wl == l.id, { wl = l.id; ListWidget.setList(ctx, l.id) }, label = { Text(l.name) }) }
            }
        }

        Section("Mes produits") {
            Text(
                "Produits appris et ajoutés à la main : renommer, rayon, prix, supprimer, ou préparer des produits qui ne sont pas dans le catalogue.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onProducts) { Text("Ouvrir mes produits (" + d.products.size + ")") }
        }

        Section("Personnes") {
            d.members.forEach { m ->
                OutlinedTextField(
                    names[m.id] ?: "", { names = names + (m.id to it) }, singleLine = true,
                    label = { Text(if (m.id == "u1") "Personne 1" else "Personne 2") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            Text("Ce téléphone est celui de :", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                d.members.forEach { m -> FilterChip(me == m.id, { me = m.id }, label = { Text(names[m.id] ?: m.name) }) }
            }
            Button(onClick = {
                d.members.forEach { m -> names[m.id]?.let { if (it.isNotBlank() && it != m.name) Ops.renameMember(m.id, it) } }
                Store.me = me
                Reminders.reschedule(ctx, Store.data.value)
                toast("Enregistré")
            }) { Text("Enregistrer") }
        }

        Section("Dropbox") {
            Text(
                when {
                    connected && lastSync > 0 -> "Connecté · dernière synchro " + SimpleDateFormat("dd/MM HH:mm", Locale.FRENCH).format(Date(lastSync))
                    connected -> "Connecté"
                    else -> "Non connecté"
                } + if (syncState == fr.cedric.famille.core.SyncState.ERROR) " · erreur : " + Store.syncMessage.value else "",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (connected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { scope.launch { if (Store.sync()) toast("Synchronisé") else toast(Store.syncMessage.value) } }) {
                        Text("Synchroniser")
                    }
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("Code Famille", Store.shareCode()))
                        toast("Code copié : colle-le sur l'autre téléphone (Option A)")
                    }) { Text("Copier le code") }
                }
                Button(onClick = {
                    scope.launch {
                        try {
                            val n = WearLink.sendConnection(ctx)
                            toast(if (n > 0) "Connexion envoyée à la montre" else "Envoyée : la montre la recevra dès qu'elle sera reliée")
                        } catch (e: Exception) {
                            toast("Montre introuvable : ${e.message}")
                        }
                    }
                }) { Text("Envoyer la connexion à la montre") }
                TextButton(onClick = { Store.disconnect(); connected = false }) {
                    Text("Se déconnecter de Dropbox", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text("Option A — l'autre téléphone est déjà connecté", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text("Sur l'autre téléphone : Réglages › Dropbox › Copier le code, puis colle-le ici.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(shareIn, { shareIn = it }, label = { Text("Code de connexion") }, modifier = Modifier.fillMaxWidth())
                Button(enabled = shareIn.isNotBlank(), onClick = {
                    try {
                        Store.importShareCode(shareIn); connected = true; toast("Connecté")
                        WearLink.pushAll(ctx)
                    } catch (e: Exception) { toast("Code invalide") }
                }) { Text("Valider le code") }

                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Option B — première connexion", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    "1. Sur dropbox.com/developers/apps : Create app › Scoped access › App folder › nom (ex. Famille-Courses).\n" +
                        "2. Onglet Permissions : cocher files.content.read et files.content.write, puis Submit.\n" +
                        "3. Onglet Settings : copier l'App key et la coller ci-dessous.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(appKey, { appKey = it }, label = { Text("App key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(enabled = appKey.isNotBlank(), onClick = {
                    Store.setAppKey(appKey)
                    val url = Store.dropbox.authorizeUrl()
                    authOpened = true
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }) { Text("Autoriser dans Dropbox") }
                if (authOpened) {
                    OutlinedTextField(code, { code = it }, label = { Text("Code affiché par Dropbox") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(enabled = code.isNotBlank(), onClick = {
                        scope.launch {
                            try {
                                Store.finishAuth(code); connected = true; toast("Dropbox connecté")
                                runCatching { WearLink.sendConnection(ctx) }
                            } catch (e: Exception) { toast(e.message ?: "Erreur") }
                        }
                    }) { Text("Valider") }
                }
            }
        }

        Section("Montre") {
            Text(
                "La montre reçoit automatiquement la connexion et les listes de ce téléphone (Bluetooth), et passe par Dropbox quand le téléphone n'est pas là (4G / Wi-Fi). Le bouton « Envoyer la connexion » ne sert qu'en dépannage.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            content()
        }
    }
}
