package fr.cedric.famille

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Lien direct téléphone <-> montre (Bluetooth), en plus de Dropbox :
 * - la connexion Dropbox est envoyée automatiquement à la montre ;
 * - les listes sont envoyées à la montre à chaque changement ;
 * - les coches faites sur la montre reviennent au téléphone, qui les envoie à Dropbox.
 */
object WearLink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    suspend fun sendConnection(ctx: Context): Int {
        if (!Store.connected) return 0
        val req = PutDataMapRequest.create("/famille/auth").apply {
            dataMap.putString("appKey", Store.dropbox.appKey)
            dataMap.putString("refresh", Store.dropbox.refreshToken ?: "")
            dataMap.putString("me", Store.me)
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(ctx).putDataItem(req).await()
        return Wearable.getNodeClient(ctx).connectedNodes.await().size
    }

    /** Envoi des données à la montre (regroupé si plusieurs changements rapprochés). */
    fun pushData(ctx: Context) {
        job?.cancel()
        job = scope.launch {
            delay(300)
            runCatching {
                val req = PutDataMapRequest.create("/famille/data").apply {
                    dataMap.putAsset("data", Asset.createFromBytes(Store.json()))
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(ctx.applicationContext).putDataItem(req).await()
            }
        }
    }

    fun pushAll(ctx: Context) {
        scope.launch { runCatching { sendConnection(ctx) } }
        pushData(ctx)
    }
}

/** Reçoit les coches et ajouts faits sur la montre. */
class PhoneListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        Store.init(this)
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED || e.dataItem.uri.path != "/famille/watch") continue
            val asset = DataMapItem.fromDataItem(e.dataItem).dataMap.getAsset("data") ?: continue
            runCatching {
                val fd = Tasks.await(Wearable.getDataClient(this).getFdForAsset(asset))
                val text = fd.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                Store.mergeExternal(AppData.parse(text))
                Store.lastWatchContact = fr.cedric.famille.core.nowMs()
            }
        }
    }
}
