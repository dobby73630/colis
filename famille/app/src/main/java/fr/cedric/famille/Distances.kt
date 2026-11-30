package fr.cedric.famille

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import fr.cedric.famille.core.http
import fr.cedric.famille.core.norm
import fr.cedric.famille.core.nowMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** Magasin le plus proche d'une enseigne, avec distance et temps en voiture. */
data class StoreDist(val brand: String, val name: String, val km: Double, val minutes: Int, val byRoad: Boolean) {
    val label: String
        get() = String.format(Locale.FRENCH, "%s · %.1f km", brand, km) + (if (byRoad) " · $minutes min" else "")
}

/**
 * Recherche les magasins autour de la position (OpenStreetMap) et calcule le
 * trajet en voiture (OSRM). Résultats gardés 30 min tant qu'on ne bouge pas.
 */
object Distances {
    val results = MutableStateFlow<Map<String, List<StoreDist>>>(emptyMap())
    val status = MutableStateFlow("")
    private val mutex = Mutex()
    private var lastLoc: Location? = null
    private var lastAt = 0L
    private val cache = HashMap<String, List<StoreDist>>() // clé : enseignes

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private suspend fun location(ctx: Context): Location? {
        if (!hasPermission(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java)
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (last != null && nowMs() - last.time < 10 * 60_000) return last
        if (Build.VERSION.SDK_INT >= 30 && providers.isNotEmpty()) {
            val p = if (LocationManager.NETWORK_PROVIDER in providers) LocationManager.NETWORK_PROVIDER else providers.first()
            val fresh = withTimeoutOrNull(12_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    lm.getCurrentLocation(p, null, ctx.mainExecutor) { cont.resume(it) }
                }
            }
            if (fresh != null) return fresh
        }
        return last
    }

    /** Met à jour les distances pour toutes les listes (clé = id de la liste). */
    suspend fun refresh(ctx: Context, lists: Map<String, List<String>>, force: Boolean = false) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val loc = location(ctx)
            if (loc == null) {
                status.value = if (hasPermission(ctx)) "Position introuvable" else "Autorise la localisation pour voir les distances"
                return@withLock
            }
            val moved = lastLoc?.distanceTo(loc)?.let { it > 1000 } ?: true
            if (force || moved || nowMs() - lastAt > 30 * 60_000) cache.clear()
            lastLoc = loc
            lastAt = nowMs()
            status.value = ""
            val out = HashMap<String, List<StoreDist>>()
            for ((listId, brands) in lists) {
                if (brands.isEmpty()) continue
                val key = brands.joinToString("|")
                val r = cache[key] ?: runCatching { search(loc, brands) }.getOrNull()?.also { cache[key] = it }
                if (r != null) out[listId] = r
                results.value = results.value + out
            }
        }
    }

    private fun search(loc: Location, brands: List<String>): List<StoreDist> {
        val rx = brands.joinToString("|") { it.replace("\"", "").replace("\\", "") }
        val q = "[out:json][timeout:25];(" +
            "nwr[\"shop\"][\"name\"~\"$rx\",i](around:40000,${loc.latitude},${loc.longitude});" +
            "nwr[\"shop\"][\"brand\"~\"$rx\",i](around:40000,${loc.latitude},${loc.longitude});" +
            ");out center 80;"
        val r = http(
            "https://overpass-api.de/api/interpreter",
            headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            body = ("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray(),
            timeoutMs = 30_000,
        )
        if (r.code != 200) throw Exception("Overpass ${r.code}")
        val els = JSONObject(r.text).optJSONArray("elements") ?: return emptyList()
        data class Shop(val brand: String, val name: String, val lat: Double, val lon: Double, val crow: Float)
        val shops = mutableListOf<Shop>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val tags = e.optJSONObject("tags") ?: continue
            val name = tags.optString("name")
            val text = norm(name + " " + tags.optString("brand"))
            val brand = brands.firstOrNull { text.contains(norm(it)) } ?: continue
            val lat = if (e.has("lat")) e.getDouble("lat") else e.optJSONObject("center")?.optDouble("lat") ?: continue
            val lon = if (e.has("lon")) e.getDouble("lon") else e.optJSONObject("center")?.optDouble("lon") ?: continue
            val d = FloatArray(1)
            Location.distanceBetween(loc.latitude, loc.longitude, lat, lon, d)
            shops += Shop(brand, name, lat, lon, d[0])
        }
        // le plus proche de chaque enseigne
        val nearest = shops.groupBy { it.brand }.mapValues { (_, v) -> v.minBy { it.crow } }.values
        return nearest.map { s ->
            val road = runCatching {
                val rr = http(
                    "https://router.project-osrm.org/route/v1/driving/" +
                        "${loc.longitude},${loc.latitude};${s.lon},${s.lat}?overview=false",
                    method = "GET", timeoutMs = 15_000,
                )
                val route = JSONObject(rr.text).getJSONArray("routes").getJSONObject(0)
                route.getDouble("distance") to route.getDouble("duration")
            }.getOrNull()
            if (road != null) StoreDist(s.brand, s.name, road.first / 1000, Math.round(road.second / 60).toInt(), true)
            else StoreDist(s.brand, s.name, s.crow / 1000.0, 0, false)
        }.sortedBy { it.km }
    }
}
