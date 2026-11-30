package fr.cedric.famille

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.nowMs
import kotlinx.coroutines.tasks.await

/** Transmet la connexion Dropbox à la montre (même appli, même clé de signature). */
object WearLink {
    suspend fun sendConnection(ctx: Context): Int {
        val req = PutDataMapRequest.create("/famille/auth").apply {
            dataMap.putString("appKey", Store.dropbox.appKey)
            dataMap.putString("refresh", Store.dropbox.refreshToken ?: "")
            dataMap.putString("me", Store.me)
            dataMap.putLong("t", nowMs())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(ctx).putDataItem(req).await()
        return Wearable.getNodeClient(ctx).connectedNodes.await().size
    }
}
