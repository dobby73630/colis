package fr.cedric.famille.wear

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

/** Reçoit du téléphone la connexion Dropbox et les listes (Bluetooth). */
class AuthListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        Store.init(this)
        WatchLink.attach(this)
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED) continue
            val m = DataMapItem.fromDataItem(e.dataItem).dataMap
            when (e.dataItem.uri.path) {
                "/famille/auth" -> applyAuth(m.getString("appKey") ?: "", m.getString("refresh") ?: "", m.getString("me") ?: "")
                "/famille/data" -> m.getAsset("data")?.let { WatchLink.readAsset(this, it) }?.let { Store.mergeExternal(it) }
            }
        }
    }
}

/** Côté montre : envoie au téléphone les coches faites ici. */
object WatchLink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var attached = false

    @Synchronized
    fun attach(ctx: Context) {
        if (attached) return
        attached = true
        val app = ctx.applicationContext
        Store.localListeners += { push(app) }
        Store.changeListeners += { ListsTile.update(app) }
    }

    private fun push(ctx: Context) {
        job?.cancel()
        job = scope.launch {
            delay(300)
            runCatching {
                val req = PutDataMapRequest.create("/famille/watch").apply {
                    dataMap.putAsset("data", Asset.createFromBytes(Store.json()))
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(ctx).putDataItem(req).await()
            }
        }
    }

    fun readAsset(ctx: Context, asset: Asset): AppData? = runCatching {
        val fd = Tasks.await(Wearable.getDataClient(ctx).getFdForAsset(asset))
        AppData.parse(fd.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
    }.getOrNull()

    /** À l'ouverture : dernières listes déjà envoyées par le téléphone. */
    suspend fun fetchData(ctx: Context) {
        runCatching {
            val items = Wearable.getDataClient(ctx).getDataItems(android.net.Uri.parse("wear://*/famille/data")).await()
            val assets = items.mapNotNull { DataMapItem.fromDataItem(it).dataMap.getAsset("data") }
            items.release()
            for (a in assets) {
                val d = kotlinx.coroutines.withContext(Dispatchers.IO) { readAsset(ctx, a) }
                if (d != null) Store.mergeExternal(d)
            }
        }
    }
}
