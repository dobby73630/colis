package fr.cedric.famille

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** Magasin d'une enseigne, avec distance et temps en voiture depuis la position. */
data class StoreDist(
    val brand: String, val name: String, val address: String,
    val km: Double, val minutes: Int, val byRoad: Boolean, val pinned: Boolean,
    val lat: Double = 0.0, val lon: Double = 0.0, val hours: String = "",
) {
    val label: String
        get() = String.format(Locale.FRENCH, "%s · %.1f km", brand, km) + (if (byRoad) " · $minutes min" else "")
}

/** Résultat d'une recherche de magasin ou d'adresse. */
data class Found(val name: String, val address: String, val lat: Double, val lon: Double, val km: Double, val type: String, val hours: String = "") {
    fun toJson() = JSONObject().put("n", name).put("a", address).put("lat", lat).put("lon", lon).put("t", type).put("h", hours)

    companion object {
        fun fromJson(o: JSONObject) = Found(o.optString("n"), o.optString("a"), o.optDouble("lat"), o.optDouble("lon"), 0.0, o.optString("t"), o.optString("h"))
    }
}

/**
 * Distances des magasins.
 * - Enseigne épinglée sur une adresse : aucune recherche, seulement le trajet.
 * - Sinon : magasins de l'enseigne autour de toi (OpenStreetMap, via Nominatim
 *   puis Photon en secours), gardés 14 jours sur le téléphone.
 * - Trajet en voiture (OSRM) gardé 1 jour ; à défaut, distance à vol d'oiseau.
 * Les services gratuits limitent les demandes : elles sont espacées, et un
 * échec ne fait jamais disparaître un résultat déjà connu.
 */
object Distances {
    val results = MutableStateFlow<Map<String, List<StoreDist>>>(emptyMap())
    val status = MutableStateFlow("")
    val errors = MutableStateFlow<Map<String, String>>(emptyMap())
    private val mutex = Mutex()
    private var lastLoc: Location? = null
    private lateinit var prefs: SharedPreferences
    private val lastCall = HashMap<String, Long>()
    private val cooldown = HashMap<String, Long>()

    private const val UA = "FamilleApp/1.0 (Android; appli familiale de listes de courses)"
    private val BAD_TYPES = setOf("fuel", "car_repair", "parking", "vending_machine", "atm", "charging_station", "car_wash")

    /** Formats de magasin reconnus dans les noms (Carrefour City, Leclerc Drive…). */
    val FORMATS = listOf("Principal", "Market", "City", "Express", "Contact", "Proxi", "Bio", "Drive")
    private val FORMAT_WORDS = FORMATS.drop(1).map { norm(it) }

    fun formatOf(f: Found, brand: String): String {
        val n = norm(f.name)
        if (n.contains("drive") || f.type == "outpost") return "Drive"
        val after = n.substringAfter(norm(brand), "").trim()
        val word = FORMAT_WORDS.firstOrNull { w -> after.split(" ", "-").any { it == w } || n.contains(" $w") }
        return word?.let { w -> FORMATS.first { norm(it) == w } } ?: "Principal"
    }

    /** « Leclerc Drive » -> (Leclerc, Drive) ; « Carrefour » -> (Carrefour, null). */
    fun splitStore(store: String): Pair<String, String?> {
        val words = store.trim().split(" ")
        val last = norm(words.last())
        if (words.size >= 2 && last in FORMAT_WORDS) return words.dropLast(1).joinToString(" ") to FORMATS.first { norm(it) == last }
        return store.trim() to null
    }

    /** Formats retenus pour une enseigne d'une liste (par défaut : tous sauf Drive). */
    fun allowedFormats(l: ShopList, store: String): Set<String> {
        splitStore(store).second?.let { return setOf(it) }
        return l.formats[store]?.toSet()?.takeIf { it.isNotEmpty() } ?: (FORMATS.toSet() - "Drive")
    }

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.applicationContext.getSharedPreferences("distances", Context.MODE_PRIVATE)
    }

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

    // ------------------------------------------------------------ réseau (poli)

    /** Une demande toutes les 1,5 s au plus par service ; pause de 10 min si le service refuse. */
    @Synchronized
    private fun get(host: String, url: String): String {
        val cd = cooldown[host] ?: 0L
        if (nowMs() < cd) throw Exception("$host saturé, nouvel essai dans ${(cd - nowMs()) / 60_000 + 1} min")
        val wait = (lastCall[host] ?: 0L) + 1500 - nowMs()
        if (wait > 0) Thread.sleep(wait)
        lastCall[host] = nowMs()
        val r = http(url, method = "GET", headers = mapOf("User-Agent" to UA, "Accept-Language" to "fr"), timeoutMs = 20_000)
        if (r.code == 429 || r.code == 403 || r.code == 503) {
            cooldown[host] = nowMs() + 10 * 60_000
            throw Exception("$host refuse les demandes (${r.code}), nouvel essai dans 10 min")
        }
        if (r.code != 200) throw Exception("$host erreur ${r.code}")
        return r.text
    }

    private fun crow(loc: Location, lat: Double, lon: Double): Double =
        FloatArray(1).also { Location.distanceBetween(loc.latitude, loc.longitude, lat, lon, it) }[0] / 1000.0

    private fun addr(road: String, num: String, cp: String, city: String) = listOf(
        listOf(num, road).filter { it.isNotBlank() }.joinToString(" "),
        listOf(cp, city).filter { it.isNotBlank() }.joinToString(" "),
    ).filter { it.isNotBlank() }.joinToString(", ")

    /** Nominatim : dans un carré d'environ 40 km autour de la position (bounded) ou classé par proximité. */
    private fun nominatim(query: String, loc: Location?, bounded: Boolean): List<Found> {
        var url = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&extratags=1&limit=40&countrycodes=fr,ch,it&q=" +
            URLEncoder.encode(query, "UTF-8")
        if (loc != null) {
            url += String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f",
                loc.longitude - 0.5, loc.latitude + 0.35, loc.longitude + 0.5, loc.latitude - 0.35)
            if (bounded) url += "&bounded=1"
        }
        val arr = JSONArray(get("nominatim", url))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val a = o.optJSONObject("address") ?: JSONObject()
            val lat = o.getString("lat").toDouble()
            val lon = o.getString("lon").toDouble()
            val city = a.optString("city").ifBlank { a.optString("town") }.ifBlank { a.optString("village") }.ifBlank { a.optString("municipality") }
            Found(
                o.optString("name").ifBlank { o.optString("display_name").substringBefore(",") },
                addr(a.optString("road"), a.optString("house_number"), a.optString("postcode"), city),
                lat, lon, if (loc != null) crow(loc, lat, lon) else 0.0, o.optString("type"),
                o.optJSONObject("extratags")?.optString("opening_hours") ?: "",
            )
        }
    }

    private fun photon(query: String, loc: Location?): List<Found> {
        val bias = if (loc != null) String.format(Locale.US, "&lat=%.5f&lon=%.5f", loc.latitude, loc.longitude) else ""
        val feats = JSONObject(get("photon", "https://photon.komoot.io/api/?q=" + URLEncoder.encode(query, "UTF-8") + bias + "&limit=40&lang=fr"))
            .optJSONArray("features") ?: return emptyList()
        val out = mutableListOf<Found>()
        for (i in 0 until feats.length()) {
            val f = feats.getJSONObject(i)
            val p = f.optJSONObject("properties") ?: continue
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val lon = c.getDouble(0)
            val lat = c.getDouble(1)
            val name = p.optString("name").ifBlank { p.optString("street") }
            if (name.isBlank()) continue
            out += Found(name, addr(p.optString("street"), p.optString("housenumber"), p.optString("postcode"), p.optString("city")),
                lat, lon, if (loc != null) crow(loc, lat, lon) else 0.0, p.optString("osm_value"))
        }
        return out
    }

    /** Recherche libre (enseigne, « Satoriz Chambéry », adresse…) pour épingler un magasin. */
    fun search(query: String, loc: Location?): List<Found> {
        val errs = mutableListOf<String>()
        val res = LinkedHashMap<String, Found>()
        val sources = listOf<() -> List<Found>>({ nominatim(query, loc, false) }, { photon(query, loc) })
        for (src in sources) {
            try {
                src().forEach { f -> res.putIfAbsent(String.format(Locale.US, "%.4f,%.4f", f.lat, f.lon), f) }
                if (res.size >= 5) break
            } catch (e: Exception) { errs += e.message ?: "erreur" }
        }
        if (res.isEmpty() && errs.isNotEmpty()) throw Exception(errs.joinToString(" ; "))
        return res.values.sortedBy { it.km }
    }

    /** Magasins d'une enseigne autour de la position (gardés 14 jours tant qu'on reste à moins de 5 km). */
    private fun brandShops(brand: String, loc: Location): List<Found> {
        val key = "brand3_" + norm(brand)
        prefs.getString(key, null)?.let { s ->
            val o = JSONObject(s)
            val center = Location("").apply { latitude = o.getDouble("lat"); longitude = o.getDouble("lon") }
            if (nowMs() - o.getLong("at") < 14L * 86_400_000 && center.distanceTo(loc) < 5000) {
                val arr = o.getJSONArray("shops")
                return (0 until arr.length()).map { Found.fromJson(arr.getJSONObject(it)).let { f -> f.copy(km = crow(loc, f.lat, f.lon)) } }
            }
        }
        val nb = norm(brand)
        val all = LinkedHashMap<String, Found>()
        var lastErr: Exception? = null
        val sources = listOf<() -> List<Found>>({ nominatim(brand, loc, true) }, { photon(brand, loc) })
        for (src in sources) {
            try {
                src().filter { norm(it.name).contains(nb) && it.km < 50 && it.type !in BAD_TYPES }
                    .forEach { f -> all.putIfAbsent(String.format(Locale.US, "%.3f,%.3f", f.lat, f.lon), f) }
            } catch (e: Exception) { lastErr = e }
        }
        val shops = all.values.toList()
        if (shops.isEmpty() && lastErr != null) throw lastErr
        prefs.edit().putString(key, JSONObject().put("lat", loc.latitude).put("lon", loc.longitude).put("at", nowMs())
            .put("shops", JSONArray(shops.map { it.toJson() })).toString()).apply()
        return shops
    }

    /** Trajet en voiture (gardé 1 jour pour une même position à ~1 km près). */
    private fun route(loc: Location, lat: Double, lon: Double): Pair<Double, Int>? {
        val key = String.format(Locale.US, "route_%.2f_%.2f_%.4f_%.4f", loc.latitude, loc.longitude, lat, lon)
        prefs.getString(key, null)?.split("|")?.let { p ->
            if (p.size == 3 && nowMs() - p[2].toLong() < 86_400_000) return p[0].toDouble() to p[1].toInt()
        }
        return runCatching {
            val j = JSONObject(get("osrm", "https://router.project-osrm.org/route/v1/driving/${loc.longitude},${loc.latitude};$lon,$lat?overview=false"))
            val r = j.getJSONArray("routes").getJSONObject(0)
            val res = r.getDouble("distance") / 1000 to Math.round(r.getDouble("duration") / 60).toInt()
            prefs.edit().putString(key, "${res.first}|${res.second}|${nowMs()}").apply()
            res
        }.getOrNull()
    }

    private fun toDist(loc: Location, brand: String, name: String, address: String, lat: Double, lon: Double, pinned: Boolean, hours: String = ""): StoreDist {
        val road = route(loc, lat, lon)
        return if (road != null) StoreDist(brand, name, address, road.first, road.second, true, pinned, lat, lon, hours)
        else StoreDist(brand, name, address, crow(loc, lat, lon), 0, false, pinned, lat, lon, hours)
    }

    /** Met à jour les distances de toutes les listes qui ont des enseignes. */
    suspend fun refresh(ctx: Context, lists: List<ShopList>, force: Boolean = false) = withContext(Dispatchers.IO) {
        init(ctx)
        mutex.withLock {
            val withStores = lists.filter { it.stores.isNotEmpty() }
            if (withStores.isEmpty()) return@withLock
            val loc = location(ctx)
            if (loc == null) {
                status.value = if (hasPermission(ctx)) "Position introuvable : active la localisation du téléphone" else ""
                return@withLock
            }
            if (force) synchronized(this@Distances) { cooldown.clear() }
            lastLoc = loc
            status.value = ""
            val errs = HashMap<String, String>()
            for (l in withStores) {
                val out = mutableListOf<StoreDist>()
                for (brand in l.stores) {
                    val pin = l.place(brand)
                    try {
                        if (pin != null) {
                            out += toDist(loc, brand, pin.name, pin.address, pin.lat, pin.lon, true, pin.hours)
                        } else {
                            val base = splitStore(brand).first
                            val allowed = allowedFormats(l, brand)
                            val best = brandShops(base, loc).filter { formatOf(it, base) in allowed }.minByOrNull { it.km }
                            if (best != null) out += toDist(loc, brand, best.name, best.address, best.lat, best.lon, false, best.hours)
                        }
                    } catch (e: Exception) {
                        errs[l.id] = e.message ?: "réseau indisponible"
                    }
                }
                if (out.isNotEmpty()) results.value = results.value + (l.id to out.sortedBy { it.km })
                else if (errs[l.id] == null) errs[l.id] = "aucun magasin trouvé : épingle le tien (⋮ › Magasins et adresses)"
            }
            errors.value = errs
        }
        runCatching { Geo.register(ctx) }
    }
}
