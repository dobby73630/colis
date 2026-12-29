package fr.cedric.famille.core

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.time.LocalDate
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString().substring(0, 12)
fun nowMs(): Long = System.currentTimeMillis()
fun today(): Long = LocalDate.now().toEpochDay()

/** Texte sans accents ni majuscules, pour les recherches. */
fun norm(s: String): String =
    Normalizer.normalize(
        s.trim().lowercase().replace("œ", "oe").replace("æ", "ae").replace("’", "'"),
        Normalizer.Form.NFD,
    )
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("\\s+"), " ")

// ------------------------------------------------------------ Membres

data class Member(
    val id: String,          // "u1" ou "u2"
    val name: String,
    val updatedAt: Long = 0,
) {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("u", updatedAt)

    companion object {
        fun fromJson(o: JSONObject) = Member(o.getString("id"), o.optString("name"), o.optLong("u"))
    }
}

// ------------------------------------------------------------ Listes

object ListType {
    const val BIO = "bio"
    const val PICARD = "picard"
    const val SUPER = "super"
    const val AUTRE = "autre"     // autre magasin
    const val TODO = "todo"       // choses à faire, sans magasin
}

/** Magasin précis choisi pour une enseigne (adresse fixe). */
data class Place(
    val brand: String,
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val hours: String = "",      // horaires au format OpenStreetMap (« Mo-Sa 09:00-19:30 »)
) {
    fun toJson() = JSONObject().put("brand", brand).put("name", name).put("addr", address).put("lat", lat).put("lon", lon)
        .put("h", hours)

    companion object {
        fun fromJson(o: JSONObject) = Place(o.optString("brand"), o.optString("name"), o.optString("addr"),
            o.optDouble("lat"), o.optDouble("lon"), o.optString("h"))
    }
}

data class ShopList(
    val id: String = newId(),
    val name: String,
    val type: String = ListType.AUTRE,
    val stores: List<String> = emptyList(),   // enseignes pour la distance
    val rayons: List<String> = emptyList(),   // ordre des rayons dans le magasin
    val places: List<Place> = emptyList(),    // magasins précis épinglés (sinon le plus proche)
    val formats: Map<String, List<String>> = emptyMap(), // enseigne -> formats retenus (vide = tous sauf drive)
    val storeRayons: Map<String, List<String>> = emptyMap(), // ordre des rayons propre à un magasin (sous-liste)
    val color: Int = 0,                       // index de couleur
    val position: Int = 0,
    val updatedAt: Long = nowMs(),
    val deleted: Boolean = false,
    val extra: String = "",
) {
    val isTodo get() = type == ListType.TODO
    /** Plusieurs magasins dans la même liste (ex. Bio : Satoriz, Biocoop, Biofrais). */
    val hasSubStores get() = stores.size >= 2
    fun place(brand: String) = places.firstOrNull { it.brand == brand }
    /** Ordre des rayons pour une sous-liste (son ordre à elle s'il existe, sinon celui de la liste). */
    fun rayonsFor(store: String?): List<String> = store?.let { storeRayons[it] }?.takeIf { it.isNotEmpty() } ?: rayons

    fun toJson() = ext(extra)
        .put("id", id).put("name", name).put("type", type)
        .put("fmt", JSONObject().also { j -> formats.forEach { (k, v) -> j.put(k, JSONArray(v)) } })
        .put("sray", JSONObject().also { j -> storeRayons.forEach { (k, v) -> j.put(k, JSONArray(v)) } })
        .put("stores", JSONArray(stores)).put("rayons", JSONArray(rayons))
        .put("places", JSONArray(places.map { it.toJson() }))
        .put("color", color).put("pos", position)
        .put("u", updatedAt).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = ShopList(
            id = o.getString("id"),
            name = o.optString("name"),
            type = o.optString("type", ListType.AUTRE),
            stores = o.optJSONArray("stores").strings(),
            rayons = o.optJSONArray("rayons").strings(),
            places = o.optJSONArray("places").objs().map(Place::fromJson),
            formats = o.optJSONObject("fmt")?.let { j -> j.keys().asSequence().associateWith { j.optJSONArray(it).strings() } } ?: emptyMap(),
            storeRayons = o.optJSONObject("sray")?.let { j -> j.keys().asSequence().associateWith { j.optJSONArray(it).strings() } } ?: emptyMap(),
            color = o.optInt("color"),
            position = o.optInt("pos"),
            updatedAt = o.optLong("u"),
            deleted = o.optBoolean("del"),
            extra = unknown(o, setOf("id", "name", "type", "stores", "rayons", "places", "fmt", "sray", "color", "pos", "u", "del")),
        )
    }
}

// ------------------------------------------------------------ Articles

data class Item(
    val id: String = newId(),
    val listId: String,
    val name: String,
    val rayon: String = "",
    val qty: String = "",
    val note: String = "",
    val photo: String = "",          // nom du fichier dans Dropbox /photos
    val stores: List<String> = emptyList(), // magasins de la liste où l'acheter ; vide = tous
    val checked: Boolean = false,
    val checkedAt: Long = 0,
    val checkU: Long = 0,            // heure précise (ms) du dernier cochage / décochage
    val recurDays: Int = 0,          // période en jours ; 0 = pas récurrent
    val recurFrom: Long = today(),   // jour (epochDay) de départ du cycle : inscription sur la liste
    val dormantUntil: Long = 0,      // jour (epochDay) de retour d'un article récurrent nettoyé
    val addedBy: String = "",
    val modBy: String = "",          // dernière personne qui l'a modifié ("auto" = récurrence)
    val who: String = "",            // tâche attribuée à : "u1", "u2", "both" ou ""
    val createdAt: Long = nowMs(),
    val updatedAt: Long = nowMs(),
    val deleted: Boolean = false,
    val extra: String = "",
) {
    /** Visible dans la liste (pas supprimé, pas en attente de sa prochaine récurrence). */
    fun isActive(day: Long = today()) = !deleted && dormantUntil <= day

    /** Prochain retour d'un article récurrent (jour epochDay). */
    fun nextDue(): Long = recurFrom + recurDays.toLong()

    /** Visible dans la sous-liste d'un magasin (null = vue « Tous »). */
    fun inStore(store: String?) = store == null || stores.isEmpty() || store in stores

    fun toJson() = ext(extra)
        .put("id", id).put("list", listId).put("name", name).put("rayon", rayon)
        .put("qty", qty).put("note", note).put("photo", photo).put("st", JSONArray(stores))
        .put("chk", checked).put("chkAt", checkedAt).put("chkU", checkU)
        .put("recd", recurDays).put("rec", recurDays / 7).put("rf", recurFrom).put("dorm", dormantUntil)
        .put("by", addedBy).put("mby", modBy).put("who", who).put("c", createdAt).put("u", updatedAt).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = Item(
            id = o.getString("id"),
            listId = o.optString("list"),
            name = o.optString("name"),
            rayon = o.optString("rayon"),
            qty = o.optString("qty"),
            note = o.optString("note"),
            photo = o.optString("photo"),
            stores = o.optJSONArray("st").strings(),
            checked = o.optBoolean("chk"),
            checkedAt = o.optLong("chkAt"),
            checkU = o.optLong("chkU", o.optLong("chkAt")),
            recurDays = if (o.has("recd")) o.optInt("recd") else o.optInt("rec") * 7,
            recurFrom = o.optLong("rf", 0).takeIf { it > 0 }
                ?: java.time.Instant.ofEpochMilli(o.optLong("c")).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay(),
            dormantUntil = o.optLong("dorm"),
            addedBy = o.optString("by"),
            modBy = o.optString("mby"),
            who = o.optString("who"),
            createdAt = o.optLong("c"),
            updatedAt = o.optLong("u"),
            deleted = o.optBoolean("del"),
            extra = unknown(o, setOf("id", "list", "name", "rayon", "qty", "note", "photo", "st", "chk", "chkAt", "chkU",
                "recd", "rec", "rf", "dorm", "by", "mby", "who", "c", "u", "del")),
        )
    }
}

/**
 * Produits connus d'une liste (achats passés et produits ajoutés à la main
 * dans « Mes produits ») : saisie prédictive, rayon habituel, dernier prix.
 */
data class Hist(
    val listId: String,
    val name: String,
    val rayon: String,
    val count: Int,
    val lastUsed: Long,
    val price: Double = -1.0,    // dernier prix payé (€), -1 = inconnu
    val priceAt: Long = 0,
    val editedAt: Long = 0,      // renommage, rayon, suppression
    val deleted: Boolean = false,
    val storePrices: Map<String, Double> = emptyMap(), // prix par magasin (sous-listes)
    val aliases: List<String> = emptyList(),           // libellés des tickets de caisse (normalisés)
    val ord: Int = 0,                                   // place dans son rayon (0 = non classé)
    val barcode: String = "",                           // code-barres scanné
    val thumb: String = "",                             // vignette (fichier dans Dropbox/photos, ~10 Ko)
    val nutri: String = "",                             // Nutri-Score (A à E)
    val extra: String = "",
) {
    val key get() = listId + "|" + norm(name)
    val hasPrice get() = price >= 0

    fun toJson() = ext(extra).put("list", listId).put("name", name)
        .put("rayon", rayon).put("n", count).put("t", lastUsed)
        .put("p", price).put("pt", priceAt).put("e", editedAt).put("del", deleted)
        .put("sp", JSONObject(storePrices as Map<*, *>)).put("al", JSONArray(aliases)).put("o", ord)
        .put("bc", barcode).put("th", thumb).put("ns", nutri)

    companion object {
        fun fromJson(o: JSONObject) = Hist(
            o.optString("list"), o.optString("name"), o.optString("rayon"),
            o.optInt("n"), o.optLong("t"),
            o.optDouble("p", -1.0), o.optLong("pt"), o.optLong("e"), o.optBoolean("del"),
            storePrices = o.optJSONObject("sp")?.let { j -> j.keys().asSequence().associateWith { j.optDouble(it) } } ?: emptyMap(),
            aliases = o.optJSONArray("al").strings(),
            ord = o.optInt("o"),
            barcode = o.optString("bc"),
            thumb = o.optString("th"),
            nutri = o.optString("ns"),
            extra = unknown(o, setOf("list", "name", "rayon", "n", "t", "p", "pt", "e", "del", "sp", "al", "o", "bc", "th", "ns")),
        )
    }
}

// ------------------------------------------------------------ Agenda

object Recur {
    const val NONE = "none"
    const val WEEK = "week"
    const val MONTH = "month"
    const val YEAR = "year"
}

data class Event(
    val id: String = newId(),
    val title: String,
    val start: Long,                  // epoch ms (heure locale)
    val allDay: Boolean = false,
    val durationMin: Int = 60,
    val assignee: String = "both",    // "u1", "u2" ou "both"
    val recur: String = Recur.NONE,
    val reminders: List<Int> = listOf(60), // minutes avant
    val note: String = "",
    val color: Int = -1,              // index de couleur choisi ; -1 = couleur de la personne
    val createdBy: String = "",
    val modifiedBy: String = "",
    val updatedAt: Long = nowMs(),
    val deleted: Boolean = false,
    val extra: String = "",
) {
    fun concerns(me: String) = assignee == "both" || assignee == me

    fun toJson() = ext(extra)
        .put("id", id).put("title", title).put("start", start).put("allDay", allDay)
        .put("dur", durationMin).put("who", assignee).put("recur", recur)
        .put("rem", JSONArray(reminders)).put("note", note).put("color", color)
        .put("cby", createdBy).put("mby", modifiedBy)
        .put("u", updatedAt).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = Event(
            id = o.getString("id"),
            title = o.optString("title"),
            start = o.optLong("start"),
            allDay = o.optBoolean("allDay"),
            durationMin = o.optInt("dur", 60),
            assignee = o.optString("who", "both"),
            recur = o.optString("recur", Recur.NONE),
            reminders = o.optJSONArray("rem").ints(),
            note = o.optString("note"),
            color = o.optInt("color", -1),
            createdBy = o.optString("cby"),
            modifiedBy = o.optString("mby"),
            updatedAt = o.optLong("u"),
            deleted = o.optBoolean("del"),
            extra = unknown(o, setOf("id", "title", "start", "allDay", "dur", "who", "recur", "rem", "note", "color",
                "cby", "mby", "u", "del")),
        )
    }
}

// ------------------------------------------------------------ Données complètes

data class AppData(
    val members: List<Member> = listOf(Member("u1", "Personne 1"), Member("u2", "Personne 2")),
    val lists: List<ShopList> = emptyList(),
    val items: List<Item> = emptyList(),
    val hist: List<Hist> = emptyList(),
    val events: List<Event> = emptyList(),
    val buys: List<Buy> = emptyList(),
    val recipes: List<Recipe> = emptyList(),
    val menu: List<MenuEntry> = emptyList(),
    val shared: Shared = Shared(),
    val extra: String = "",
) {
    fun memberName(id: String) = when (id) {
        "both" -> "Les deux"
        else -> members.firstOrNull { it.id == id }?.name ?: id
    }

    val visibleLists get() = lists.filter { !it.deleted }.sortedBy { it.position }
    fun list(id: String) = lists.firstOrNull { it.id == id && !it.deleted }
    fun itemsOf(listId: String) = items.filter { it.listId == listId && it.isActive() }
    val products get() = hist.filter { !it.deleted }

    /** Produit déjà scanné (n'importe quelle liste) pour ce code-barres. */
    fun byBarcode(code: String): Hist? = hist.firstOrNull { !it.deleted && it.barcode == code }

    /** Vignette connue pour un article (produit scanné du même nom dans la liste). */
    fun thumbOf(listId: String, name: String): String {
        val n = norm(name)
        return hist.firstOrNull { !it.deleted && it.listId == listId && norm(it.name) == n && it.thumb.isNotBlank() }?.thumb ?: ""
    }

    /** Place d'un produit dans son rayon (ordre choisi dans les réglages), sinon très loin. */
    fun productOrder(listId: String, name: String): Int {
        val n = norm(name)
        return hist.firstOrNull { !it.deleted && it.listId == listId && norm(it.name) == n }?.ord?.takeIf { it > 0 } ?: 100_000
    }

    /** Dernier prix connu d'un produit (cette liste d'abord, sinon une autre). */
    fun priceOf(listId: String, name: String, store: String? = null): Double? {
        val n = norm(name)
        if (store != null) hist.firstOrNull { !it.deleted && it.listId == listId && norm(it.name) == n }
            ?.storePrices?.get(store)?.let { return it }
        val own = hist.firstOrNull { !it.deleted && it.listId == listId && norm(it.name) == n && it.hasPrice }
        return (own ?: hist.filter { !it.deleted && norm(it.name) == n && it.hasPrice }.maxByOrNull { it.priceAt })?.price
    }

    fun toJson(): JSONObject = JSONObject()
        .put("v", 1)
        .put("members", JSONArray(members.map { it.toJson() }))
        .put("lists", JSONArray(lists.map { it.toJson() }))
        .put("items", JSONArray(items.map { it.toJson() }))
        .put("hist", JSONArray(hist.map { it.toJson() }))
        .put("events", JSONArray(events.map { it.toJson() }))
        .put("buys", JSONArray(buys.map { it.toJson() }))
        .put("recipes", JSONArray(recipes.map { it.toJson() }))
        .put("menu", JSONArray(menu.map { it.toJson() }))
        .put("shared", shared.toJson())
        .also { j -> if (extra.isNotBlank()) runCatching { JSONObject(extra) }.getOrNull()?.let { x -> x.keys().forEach { k -> j.put(k, x.get(k)) } } }

    companion object {
        fun fromJson(o: JSONObject) = AppData(
            members = o.optJSONArray("members").objs().map(Member::fromJson)
                .ifEmpty { AppData().members },
            lists = o.optJSONArray("lists").objs().map(ShopList::fromJson),
            items = o.optJSONArray("items").objs().map(Item::fromJson),
            hist = o.optJSONArray("hist").objs().map(Hist::fromJson),
            events = o.optJSONArray("events").objs().map(Event::fromJson),
            buys = o.optJSONArray("buys").objs().map(Buy::fromJson),
            recipes = o.optJSONArray("recipes").objs().map(Recipe::fromJson),
            menu = o.optJSONArray("menu").objs().map(MenuEntry::fromJson),
            shared = Shared.fromJson(o.optJSONObject("shared")),
            extra = unknown(o, setOf("v", "members", "lists", "items", "hist", "events", "buys", "recipes", "menu", "shared")),
        )

        fun parse(text: String): AppData = fromJson(JSONObject(text))

        /** Listes de départ (premier lancement). */
        fun initial(): AppData {
            val t = 1L // très ancien : une version distante l'emporte toujours
            return AppData(
                members = listOf(Member("u1", "Personne 1", t), Member("u2", "Personne 2", t)),
                lists = listOf(
                    ShopList("bio", "Bio", ListType.BIO, listOf("Satoriz", "Biocoop", "Biofrais"),
                        Catalog.defaultRayons(ListType.BIO), color = 0, position = 0, updatedAt = t),
                    ShopList("picard", "Picard", ListType.PICARD, listOf("Picard"),
                        Catalog.defaultRayons(ListType.PICARD), color = 1, position = 1, updatedAt = t),
                    ShopList("super", "Supermarché", ListType.SUPER, listOf("Leclerc", "Carrefour"),
                        Catalog.defaultRayons(ListType.SUPER), color = 2, position = 2, updatedAt = t),
                    ShopList("todo", "Choses à faire", ListType.TODO, color = 3, position = 3, updatedAt = t),
                ),
            )
        }
    }
}

// ------------------------------------------------------------ Fusion

private const val TOMBSTONE_DAYS = 60L

/**
 * Fusionne deux versions (locale et Dropbox) : pour chaque élément, la
 * modification la plus récente l'emporte. Les suppressions sont gardées
 * 60 jours pour que l'autre appareil les reçoive.
 */
fun merge(a: AppData, b: AppData): AppData {
    val limit = nowMs() - TOMBSTONE_DAYS * 86_400_000L
    fun <T> m(x: List<T>, y: List<T>, id: (T) -> String, u: (T) -> Long, del: (T) -> Boolean): List<T> {
        val map = LinkedHashMap<String, T>()
        for (e in x + y) {
            val k = id(e)
            val cur = map[k]
            if (cur == null || u(e) > u(cur)) map[k] = e
        }
        return map.values.filter { !(del(it) && u(it) < limit) }
    }
    val hist = LinkedHashMap<String, Hist>()
    for (h in a.hist + b.hist) {
        val cur = hist[h.key]
        hist[h.key] = if (cur == null) h else {
            val base = if (h.editedAt != cur.editedAt) (if (h.editedAt > cur.editedAt) h else cur)
                else if (h.lastUsed >= cur.lastUsed) h else cur
            val pr = if (h.priceAt >= cur.priceAt) h else cur
            val other = if (pr === h) cur else h
            base.copy(count = maxOf(h.count, cur.count), lastUsed = maxOf(h.lastUsed, cur.lastUsed),
                price = pr.price, priceAt = pr.priceAt,
                storePrices = other.storePrices + pr.storePrices,
                barcode = base.barcode.ifBlank { if (base === h) cur.barcode else h.barcode },
                thumb = base.thumb.ifBlank { if (base === h) cur.thumb else h.thumb },
                nutri = base.nutri.ifBlank { if (base === h) cur.nutri else h.nutri },
                aliases = (h.aliases + cur.aliases).distinct().sorted())
        }
    }
    return AppData(
        members = m(a.members, b.members, { it.id }, { it.updatedAt }, { false }),
        lists = m(a.lists, b.lists, { it.id }, { it.updatedAt }, { it.deleted }),
        items = mergeItems(a.items, b.items, limit),
        hist = hist.values.toList(),
        events = m(a.events, b.events, { it.id }, { it.updatedAt }, { it.deleted }),
        buys = m(a.buys, b.buys, { it.id }, { it.updatedAt }, { it.deleted })
            .filter { it.day > today() - 800 }, // ~2 ans d'historique
        recipes = m(a.recipes, b.recipes, { it.id }, { it.updatedAt }, { it.deleted }),
        menu = m(a.menu, b.menu, { it.id }, { it.updatedAt }, { it.deleted }).filter { it.day > today() - 60 },
        shared = if (a.shared.updatedAt >= b.shared.updatedAt) a.shared else b.shared,
        extra = if (a.extra.length >= b.extra.length) a.extra else b.extra,
    ).canonical()
}

/**
 * Articles : la version la plus récente l'emporte, mais l'état coché suit
 * toujours le geste le plus récent (à la milliseconde), même si l'autre
 * téléphone a modifié autre chose sur l'article entre-temps. Un article coché
 * hors réseau reste donc coché après la synchro.
 */
private fun mergeItems(x: List<Item>, y: List<Item>, limit: Long): List<Item> {
    val map = LinkedHashMap<String, Item>()
    for (e in x + y) {
        val cur = map[e.id]
        map[e.id] = when {
            cur == null -> e
            else -> {
                val base = if (e.updatedAt > cur.updatedAt) e else cur
                val chk = if (e.checkU > cur.checkU) e else if (cur.checkU > e.checkU) cur else base
                base.copy(checked = chk.checked, checkedAt = chk.checkedAt, checkU = chk.checkU)
            }
        }
    }
    return map.values.filter { !(it.deleted && it.updatedAt < limit) }
}

// ------------------------------------------------------------ JSON utils

/**
 * Champs inconnus d'une version plus récente de l'appli : conservés tels quels,
 * pour qu'un appareil pas encore mis à jour (la montre…) ne les efface pas.
 */
fun unknown(o: JSONObject, known: Set<String>): String {
    val keys = o.keys().asSequence().filter { it !in known }.sorted().toList()
    if (keys.isEmpty()) return ""
    val j = JSONObject()
    keys.forEach { j.put(it, o.get(it)) }
    return j.toString()
}

fun ext(extra: String): JSONObject = if (extra.isBlank()) JSONObject() else runCatching { JSONObject(extra) }.getOrElse { JSONObject() }

fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

fun JSONArray?.ints(): List<Int> =
    if (this == null) emptyList() else (0 until length()).map { optInt(it) }

fun JSONArray?.objs(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** « tous les jours », « tous les 3 jours », « chaque semaine », « toutes les 2 semaines ». */
fun periodLabel(days: Int): String = when {
    days <= 0 -> ""
    days == 1 -> "tous les jours"
    days % 7 == 0 && days == 7 -> "chaque semaine"
    days % 7 == 0 -> "toutes les ${days / 7} semaines"
    else -> "tous les $days jours"
}

/** Montant arrondi à l'euro supérieur. */
fun euros(v: Double): String =
    if (kotlin.math.abs(v) >= 1000) "${kotlin.math.round(v).toLong()} €" else String.format(java.util.Locale.FRENCH, "%.2f €", v)
