package fr.cedric.famille.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import fr.cedric.famille.core.Store

/** Reçoit la connexion Dropbox envoyée depuis les réglages du téléphone. */
class AuthListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        Store.init(this)
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED || e.dataItem.uri.path != "/famille/auth") continue
            val m = DataMapItem.fromDataItem(e.dataItem).dataMap
            applyAuth(m.getString("appKey") ?: "", m.getString("refresh") ?: "", m.getString("me") ?: "")
        }
    }
}
