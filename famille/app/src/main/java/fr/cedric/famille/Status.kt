package fr.cedric.famille

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import fr.cedric.famille.core.nowMs
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun ago(t: Long): String {
    if (t <= 0) return "jamais"
    val m = (nowMs() - t) / 60_000
    return when {
        m < 1 -> "à l'instant"
        m < 60 -> "il y a $m min"
        m < 48 * 60 -> "il y a ${m / 60} h"
        else -> SimpleDateFormat("dd/MM HH:mm", Locale.FRENCH).format(Date(t))
    }
}

/** État de la synchro de chaque appareil + restauration d'une sauvegarde. */
@Composable
fun StatusScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<JSONObject>?>(null) }
    var backups by remember { mutableStateOf<List<String>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    var restoring by remember { mutableStateOf<String?>(null) }

    fun load() {
        msg = "Chargement…"
        scope.launch {
            try {
                devices = Store.deviceStatuses()
                backups = Store.backups()
                msg = ""
            } catch (e: Exception) { msg = "Dropbox injoignable : ${e.message}" }
        }
    }
    LaunchedEffect(Unit) { load() }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
                Text("État de la synchro", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            }
            if (msg.isNotBlank()) Text(msg, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text("Ce téléphone", fontWeight = FontWeight.SemiBold)
                    Text("Dernière synchro Dropbox : " + ago(Store.lastSync.value), fontSize = 13.sp)
                    Text("Dernier échange avec la montre (Bluetooth) : " + ago(Store.lastWatchContact), fontSize = 13.sp)
                    if (Store.syncMessage.value.isNotBlank()) Text("Erreur : " + Store.syncMessage.value, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        items(devices.orEmpty().filter { it.optString("id") != Store.deviceId }.sortedBy { it.optString("name") }) { j ->
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(j.optString("name") + "  (v" + j.optString("version") + ")", fontWeight = FontWeight.SemiBold)
                    Text("Dernière synchro Dropbox : " + ago(j.optLong("sync")), fontSize = 13.sp)
                    if (j.optString("kind") == "phone" && j.optLong("watch") > 0)
                        Text("Montre reliée : " + ago(j.optLong("watch")), fontSize = 13.sp)
                }
            }
        }
        item { OutlinedButton(onClick = { load() }) { Text("Actualiser") } }
        item {
            Text("Sauvegardes (Dropbox/Sauvegardes)", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            Text("Une par jour, 30 jours gardés. Restaurer remet tout comme ce jour-là, sur les deux téléphones et la montre.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(backups) { p ->
            val day = p.substringAfterLast('_').removeSuffix(".json")
            Text("Sauvegarde du $day", modifier = Modifier.fillMaxWidth().clickable { restoring = p }.padding(vertical = 12.dp))
            HorizontalDivider()
        }
    }

    restoring?.let { p ->
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text("Restaurer cette sauvegarde ?") },
            text = { Text("Listes, articles, prix, agenda et repas reviennent à leur état du " + p.substringAfterLast('_').removeSuffix(".json") +
                ". Ce qui a été ajouté depuis sera supprimé, sur tous les appareils.") },
            confirmButton = {
                TextButton(onClick = {
                    restoring = null
                    scope.launch {
                        try {
                            Ops.restore(Store.readBackup(p))
                            Toast.makeText(ctx, "Sauvegarde restaurée", Toast.LENGTH_LONG).show()
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "Échec : ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Restaurer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { restoring = null }) { Text("Annuler") } },
        )
    }
}
