package fr.cedric.famille

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.nowMs
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Horaires d'ouverture au format OpenStreetMap, version simple :
 * « Mo-Fr 09:00-12:30,14:00-19:00; Sa 09:00-19:00; Su off », « 24/7 ».
 * Retourne null si les horaires sont inconnus ou illisibles.
 */
object Hours {
    private val DAYS = listOf("mo", "tu", "we", "th", "fr", "sa", "su")

    fun isOpen(spec: String, at: LocalDateTime = LocalDateTime.now()): Boolean? {
        val s = spec.trim().lowercase()
        if (s.isBlank()) return null
        if (s == "24/7") return true
        val day = at.dayOfWeek.value - 1 // 0 = lundi
        var result: Boolean? = null
        try {
            for (ruleRaw in s.split(";")) {
                val rule = ruleRaw.trim()
                if (rule.isEmpty() || rule.startsWith("ph")) continue
                val m = Regex("^((?:[a-z]{2}(?:-[a-z]{2})?)(?:,(?:[a-z]{2}(?:-[a-z]{2})?))*)?\\s*(.*)$").find(rule) ?: continue
                val daysPart = m.groupValues[1]
                val timePart = m.groupValues[2].trim()
                val days = if (daysPart.isBlank()) (0..6).toSet() else daysPart.split(",").flatMap { d ->
                    val p = d.split("-")
                    val a = DAYS.indexOf(p[0])
                    val b = if (p.size > 1) DAYS.indexOf(p[1]) else a
                    if (a < 0 || b < 0) emptyList() else if (a <= b) (a..b).toList() else (a..6).toList() + (0..b).toList()
                }.toSet()
                if (day !in days) continue
                if (timePart == "off" || timePart == "closed") { result = false; continue }
                if (timePart.isBlank()) { result = true; continue }
                val now = at.toLocalTime()
                result = timePart.split(",").any { r ->
                    val t = r.trim().split("-")
                    if (t.size != 2) false else {
                        val from = LocalTime.parse(t[0].trim().padStart(5, '0'))
                        val toS = t[1].trim()
                        val to = if (toS == "24:00") LocalTime.MAX else LocalTime.parse(toS.padStart(5, '0'))
                        !now.isBefore(from) && now.isBefore(to)
                    }
                }
            }
        } catch (e: Exception) {
            return null
        }
        return result
    }

    /** Sans horaires connus : heures d'ouverture habituelles (lun-sam 8h30-20h, dim 9h-12h30). */
    fun likelyOpen(at: LocalDateTime = LocalDateTime.now()): Boolean {
        val t = at.toLocalTime()
        return if (at.dayOfWeek == DayOfWeek.SUNDAY) t.isAfter(LocalTime.of(9, 0)) && t.isBefore(LocalTime.of(12, 30))
        else t.isAfter(LocalTime.of(8, 30)) && t.isBefore(LocalTime.of(20, 0))
    }
}

/**
 * Rappel près d'un magasin : zone de 250 m autour des magasins retenus (épinglés
 * ou les plus proches). En y entrant, une notification seulement si le magasin
 * est ouvert et s'il reste des articles à y prendre.
 */
object Geo {
    fun enabled(ctx: Context) = ctx.getSharedPreferences("geo", Context.MODE_PRIVATE).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("geo", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
        if (!on) runCatching { LocationServices.getGeofencingClient(ctx).removeGeofences(pending(ctx)) }
    }

    fun hasBackground(ctx: Context) = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 4242, Intent(ctx, GeofenceReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    /** (Ré)enregistre les zones à partir des magasins trouvés par Distances. */
    @SuppressLint("MissingPermission")
    fun register(ctx: Context) {
        if (!enabled(ctx) || !Distances.hasPermission(ctx) || !hasBackground(ctx)) return
        val prefs = ctx.getSharedPreferences("geo", Context.MODE_PRIVATE)
        val fences = mutableListOf<Geofence>()
        val ed = prefs.edit()
        for ((listId, stores) in Distances.results.value) {
            for (s in stores) {
                if (s.lat == 0.0 && s.lon == 0.0) continue
                val id = "$listId|${s.brand}"
                ed.putString("hours_$id", s.hours).putString("name_$id", s.name)
                fences += Geofence.Builder().setRequestId(id)
                    .setCircularRegion(s.lat, s.lon, 250f)
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                    .build()
            }
        }
        ed.apply()
        if (fences.isEmpty()) return
        val req = GeofencingRequest.Builder().setInitialTrigger(0).addGeofences(fences.take(90)).build()
        val client = LocationServices.getGeofencingClient(ctx)
        client.removeGeofences(pending(ctx)).addOnCompleteListener {
            runCatching { client.addGeofences(req, pending(ctx)) }
        }
    }
}

class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val ev = GeofencingEvent.fromIntent(intent) ?: return
        if (ev.hasError() || ev.geofenceTransition != Geofence.GEOFENCE_TRANSITION_ENTER) return
        Store.init(ctx)
        val prefs = ctx.getSharedPreferences("geo", Context.MODE_PRIVATE)
        val d = Store.data.value
        for (g in ev.triggeringGeofences.orEmpty()) {
            val id = g.requestId
            val listId = id.substringBefore("|")
            val brand = id.substringAfter("|")
            val list = d.list(listId) ?: continue
            // magasin fermé (ou horaires inconnus en dehors des heures habituelles) : pas de notification
            val open = Hours.isOpen(prefs.getString("hours_$id", "") ?: "") ?: Hours.likelyOpen()
            if (!open) continue
            if (nowMs() - prefs.getLong("last_$id", 0) < 3 * 3600_000L) continue
            val store = if (list.hasSubStores) brand else null
            val todo = d.itemsOf(listId).filter { !it.checked && it.inStore(store) }
            if (todo.isEmpty()) continue
            prefs.edit().putLong("last_$id", nowMs()).apply()
            Notifs.show(
                ctx, ("geo$id").hashCode(), Notifs.CH_SHOP,
                "$brand à proximité · ${todo.size} article${if (todo.size > 1) "s" else ""}",
                todo.take(8).joinToString(", ") { it.name }, tab = "lists:$listId",
            )
        }
    }
}
