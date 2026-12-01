package fr.cedric.famille

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import fr.cedric.famille.core.Place
import fr.cedric.famille.core.ShopList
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

/** Magasin d'une enseigne, avec distance et temps en voiture depuis la position. */
data class StoreDist(
    val brand: String, val name: String, val address: String,
    val km: Double, val minutes: Int, val byRoad: Boolean, val pinned: Boolean,
) {
    val label: String
        get() = String.format(Locale.FRENCH, "%s · %.1f km", brand, km) + (if (byRoad) " · $minutes min" else "")
}

/** Résultat d'une recherche de magasin (pour épingler une adresse). */
data class Found(val name: String, val address: String, val lat: Double, val lon: Double, val km: Double, val type: String)

/**
 * Distances des magasins : enseigne épinglée sur une adresse précise, sinon
 * le magasin de l'enseigne le plus proche (recherche Photon / OpenStreetMap).
 * Trajet en voiture : OSRM. Services gratuits, sans clé.
 */
object Distances {
    val results = MutableStateFlow<Map<String, List<StoreDist>>>(emptyMap())
    val status = MutableStateFlow("")
    val errors = MutableStateFlow<Map<String, String>>(emptyMap())
    private val mutex = Mutex()
    private var lastLoc: Location? = null
    private var lastAt = 0L
    private val cache = HashMap<String, StoreDist?>() // clé : enseigne ou adresse épinglée

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun location(ctx: Context): Location? {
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
        return last ?: lastLoc
    }

    /** Met à jour les distances de toutes les listes qui ont des enseignes. */
    suspend fun refresh(ctx: Context, lists: List<ShopList>, force: Boolean = false) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val withStores = lists.filter { it.stores.isNotEmpty() }
            if (withStores.isEmpty()) return@withLock
            val loc = location(ctx)
            if (loc == null) {
                status.value = if (hasPermission(ctx)) "Position introuvable : active la localisation du téléphone" else ""
                return@withLock
            }
            val moved = lastLoc?.distanceTo(loc)?.let { it > 1000 } ?: true
            if (force || moved || nowMs() - lastAt > 30 * 60_000) cache.clear()
            lastLoc = loc
            lastAt = nowMs()
            status.value = ""
            val errs = HashMap<String, String>()
            for (l in withStores) {
                val out = mutableListOf<StoreDist>()
                for (brand in l.stores) {
                    val pin = l.place(brand)
                    val key = if (pin != null) "pin|${pin.lat}|${pin.lon}" else "brand|" + norm(brand)
                    if (!cache.containsKey(key)) {
                        try {
                            cache[key] = if (pin != null) toPlace(loc, brand, pin) else nearest(loc, brand)
                        } catch (e: Exception) {
                            errs[l.id] = "réseau indisponible"
                            continue
                        }
                    }
                    cache[key]?.let { out += it }
                }
                if (out.isEmpty() && errs[l.id] == null) errs[l.id] = "aucun magasin trouvé à moins de 50 km"
                results.value = results.value + (l.id to out.sortedBy { it.km })
            }
            errors.value = errs
        }
    }

    private fun toPlace(loc: Location, brand: String, p: Place): StoreDist {
        val road = route(loc, p.lat, p.lon)
        val d = FloatArray(1)
        Location.distanceBetween(loc.latitude, loc.longitude, p.lat, p.lon, d)
        return if (road != null) StoreDist(brand, p.name, p.address, road.first, road.second, true, true)
        else StoreDist(brand, p.name, p.address, d[0] / 1000.0, 0, false, true)
    }

    private fun nearest(loc: Location, brand: String): StoreDist? {
        val found = search(brand, loc).filter { norm(it.name).contains(norm(brand)) && it.km < 50 }
        // on préfère les vrais magasins aux drives, stations-service et petites supérettes
        val good = found.filter { it.type !in setOf("convenience", "fuel", "outpost", "car_repair", "parking") &&
            !norm(it.name).contains("drive") && !norm(it.name).contains("station") }
        val best = (good.ifEmpty { found }).minByOrNull { it.km } ?: return null
        return toPlace(loc, brand, Place(brand, best.name, best.address, best.lat, best.lon)).copy(pinned = false)
    }

    private fun route(loc: Location, lat: Double, lon: Double): Pair<Double, Int>? = runCatching {
        val r = http(
            "https://router.project-osrm.org/route/v1/driving/${loc.longitude},${loc.latitude};$lon,$lat?overview=false",
            method = "GET", timeoutMs = 15_000,
        )
        val route = JSONObject(r.text).getJSONArray("routes").getJSONObject(0)
        route.getDouble("distance") / 1000 to Math.round(route.getDouble("duration") / 60).toInt()
    }.getOrNull()

    /** Recherche de magasins autour d'une position (nom, enseigne, ville…). */
    fun search(query: String, loc: Location?): List<Found> {
        val bias = if (loc != null) "&lat=${loc.latitude}&lon=${loc.longitude}" else ""
        val r = http(
            "https://photon.komoot.io/api/?q=" + URLEncoder.encode(query, "UTF-8") + bias + "&limit=25&lang=fr",
            method = "GET", timeoutMs = 20_000,
        )
        if (r.code != 200) throw Exception("Photon ${r.code}")
        val feats = JSONObject(r.text).optJSONArray("features") ?: return emptyList()
        val out = mutableListOf<Found>()
        for (i in 0 until feats.length()) {
            val f = feats.getJSONObject(i)
            val p = f.optJSONObject("properties") ?: continue
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val lon = c.getDouble(0)
            val lat = c.getDouble(1)
            val name = p.optString("name")
            if (name.isBlank()) continue
            val addr = listOf(
                listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotBlank() }.joinToString(" "),
                listOf(p.optString("postcode"), p.optString("city")).filter { it.isNotBlank() }.joinToString(" "),
            ).filter { it.isNotBlank() }.joinToString(", ")
            val km = if (loc != null) FloatArray(1).also { Location.distanceBetween(loc.latitude, loc.longitude, lat, lon, it) }[0] / 1000.0 else 0.0
            out += Found(name, addr, lat, lon, km, p.optString("osm_value"))
        }
        return out.sortedBy { it.km }
    }
}
