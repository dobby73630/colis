package fr.cedric.famille.core

import org.json.JSONArray
import org.json.JSONObject

/** Un achat (article coché) : sert aux dépenses par mois et par magasin. */
data class Buy(
    val id: String,              // id de l'article + heure du cochage
    val itemId: String,
    val day: Long,               // epochDay
    val listId: String,
    val store: String,           // sous-liste / enseigne, "" si inconnue
    val name: String,
    val qty: Int,
    val price: Double,           // prix unitaire au moment de l'achat, -1 = inconnu
    val by: String,
    val updatedAt: Long = nowMs(),
    val deleted: Boolean = false,
) {
    fun toJson() = JSONObject().put("id", id).put("item", itemId).put("day", day).put("list", listId)
        .put("st", store).put("name", name).put("q", qty).put("p", price).put("by", by)
        .put("u", updatedAt).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = Buy(
            o.optString("id"), o.optString("item"), o.optLong("day"), o.optString("list"), o.optString("st"),
            o.optString("name"), o.optInt("q", 1), o.optDouble("p", -1.0), o.optString("by"),
            o.optLong("u"), o.optBoolean("del"),
        )
    }
}

/** Ingrédient d'une recette : nom + liste (et magasin) où il s'achète. */
data class Ingredient(val name: String, val listId: String, val qty: String = "") {
    fun toJson() = JSONObject().put("n", name).put("l", listId).put("q", qty)

    companion object {
        fun fromJson(o: JSONObject) = Ingredient(o.optString("n"), o.optString("l"), o.optString("q"))
    }
}

data class Recipe(
    val id: String = newId(),
    val name: String,
    val ingredients: List<Ingredient> = emptyList(),
    val updatedAt: Long = nowMs(),
    val deleted: Boolean = false,
) {
    fun toJson() = JSONObject().put("id", id).put("name", name)
        .put("ing", JSONArray(ingredients.map { it.toJson() })).put("u", updatedAt).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = Recipe(
            o.optString("id"), o.optString("name"), o.optJSONArray("ing").objs().map(Ingredient::fromJson),
            o.optLong("u"), o.optBoolean("del"),
        )
    }
}

/** Repas prévu un jour donné. */
data class MenuEntry(
    val id: String = newId(),
    val day: Long,
    val recipeId: String,
    val sent: Boolean = false,   // ingrédients déjà ajoutés aux listes
    val updatedAt: Long = nowMs(),
    val deleted: Boolean = false,
) {
    fun toJson() = JSONObject().put("id", id).put("day", day).put("r", recipeId).put("sent", sent)
        .put("u", updatedAt).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = MenuEntry(
            o.optString("id"), o.optLong("day"), o.optString("r"), o.optBoolean("sent"), o.optLong("u"), o.optBoolean("del"),
        )
    }
}

/** Réglages partagés entre les deux téléphones. */
data class Shared(
    val budget: Double = 0.0,    // budget courses mensuel, 0 = aucun
    val updatedAt: Long = 0,
) {
    fun toJson() = JSONObject().put("budget", budget).put("u", updatedAt)

    companion object {
        fun fromJson(o: JSONObject?) = if (o == null) Shared() else Shared(o.optDouble("budget"), o.optLong("u"))
    }
}

/** Jours fériés en France pour une année. */
fun joursFeries(year: Int): Map<java.time.LocalDate, String> {
    // Pâques (algorithme de Meeus)
    val a = year % 19
    val b = year / 100
    val c = year % 100
    val d = b / 4
    val e = b % 4
    val f = (b + 8) / 25
    val g = (b - f + 1) / 3
    val h = (19 * a + b - d - g + 15) % 30
    val i = c / 4
    val k = c % 4
    val l = (32 + 2 * e + 2 * i - h - k) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val month = (h + l - 7 * m + 114) / 31
    val day = ((h + l - 7 * m + 114) % 31) + 1
    val easter = java.time.LocalDate.of(year, month, day)
    fun dt(mo: Int, dd: Int) = java.time.LocalDate.of(year, mo, dd)
    return linkedMapOf(
        dt(1, 1) to "Jour de l'an",
        easter.plusDays(1) to "Lundi de Pâques",
        dt(5, 1) to "Fête du travail",
        dt(5, 8) to "Victoire 1945",
        easter.plusDays(39) to "Ascension",
        easter.plusDays(50) to "Lundi de Pentecôte",
        dt(7, 14) to "Fête nationale",
        dt(8, 15) to "Assomption",
        dt(11, 1) to "Toussaint",
        dt(11, 11) to "Armistice",
        dt(12, 25) to "Noël",
    )
}
