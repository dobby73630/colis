package fr.cedric.famille.core

import android.content.Context

/**
 * Base de produits de départ (assets/catalogue.txt), par type de liste et par
 * rayon. La saisie prédictive s'enrichit ensuite de vos propres achats.
 */
object Catalog {
    // type -> (rayon -> produits), dans l'ordre du fichier
    private var tables: Map<String, LinkedHashMap<String, List<String>>> = emptyMap()
    // type -> produit normalisé -> rayon
    private var index: Map<String, Map<String, String>> = emptyMap()

    @Synchronized
    fun load(ctx: Context) {
        if (tables.isNotEmpty()) return
        val t = LinkedHashMap<String, LinkedHashMap<String, List<String>>>()
        var type: String? = null
        var rayon: String? = null
        ctx.assets.open("catalogue.txt").bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                when {
                    line.isEmpty() || line.startsWith("# ") -> {}
                    line.startsWith("@") -> { type = line.substring(1); t[type!!] = LinkedHashMap(); rayon = null }
                    line.startsWith("#") -> { rayon = line.substring(1).trim(); t[type!!]!![rayon!!] = emptyList() }
                    type != null && rayon != null -> {
                        val m = t[type!!]!!
                        m[rayon!!] = m[rayon!!]!! + line.split("|").map { it.trim() }.filter { it.isNotEmpty() }
                    }
                }
            }
        }
        tables = t
        index = t.mapValues { (_, m) ->
            val idx = HashMap<String, String>()
            for ((r, ps) in m) for (p in ps) idx.putIfAbsent(norm(p), r)
            idx
        }
    }

    private fun key(type: String) = when (type) {
        ListType.BIO -> "bio"
        ListType.PICARD -> "picard"
        ListType.TODO -> "todo"
        else -> "super"
    }

    private fun table(type: String): Map<String, List<String>> = tables[key(type)] ?: emptyMap()

    fun defaultRayons(type: String): List<String> = table(type).keys.toList()

    fun products(type: String): List<String> = table(type).values.flatten().distinct()

    fun rayonOf(type: String, name: String): String? {
        val idx = index[key(type)] ?: return null
        val n = norm(name)
        idx[n]?.let { return it }
        // pluriel / singulier
        val s = n.trimEnd('s', 'x')
        idx.entries.firstOrNull { it.key.trimEnd('s', 'x') == s }?.let { return it.value }
        // le nom commence par un produit connu (ex. « Yaourts à la vanille » → Yaourts)
        idx.entries.filter { n.startsWith(it.key + " ") }.maxByOrNull { it.key.length }?.let { return it.value }
        // premier mot
        val first = n.split(" ").first().trimEnd('s', 'x')
        if (first.length >= 3) idx.entries.firstOrNull { it.key.split(" ").first().trimEnd('s', 'x') == first }?.let { return it.value }
        return null
    }

    val TYPE_LABELS = linkedMapOf(
        ListType.BIO to "Magasin bio",
        ListType.SUPER to "Supermarché",
        ListType.PICARD to "Surgelés (Picard)",
        ListType.AUTRE to "Autre magasin",
        ListType.TODO to "Choses à faire",
    )
}
