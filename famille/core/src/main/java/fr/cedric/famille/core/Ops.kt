package fr.cedric.famille.core

/** Actions sur les listes et l'agenda, communes au téléphone et à la montre. */
object Ops {

    private fun AppData.withItem(id: String, f: (Item) -> Item) =
        copy(items = items.map { if (it.id == id) f(it).copy(updatedAt = nowMs(), modBy = Store.me) else it })

    /**
     * Récurrence : X semaines après l'inscription sur la liste, l'article
     * revient non coché (qu'il ait été coché, nettoyé ou non), et un nouveau
     * cycle commence. Appelé à l'ouverture et à chaque synchro.
     */
    fun applyRecurrence() {
        val day = today()
        fun due(it: Item) = !it.deleted && it.recurDays > 0 && it.nextDue() <= day
        if (Store.data.value.items.none { due(it) }) return
        Store.update { d ->
            d.copy(items = d.items.map {
                if (!due(it)) return@map it
                val step = it.recurDays.toLong()
                var next = it.nextDue()
                while (next + step <= day) next += step
                // heure identique sur les deux téléphones (minuit du jour du retour) : un article
                // coché ensuite, même hors réseau, reste coché après la synchro
                val midnight = java.time.LocalDate.ofEpochDay(next).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                it.copy(checked = false, checkedAt = 0, checkU = midnight, dormantUntil = 0, recurFrom = next,
                    updatedAt = nowMs(), modBy = "auto")
            })
        }
    }

    /** Rayon le plus probable pour un article dans une liste. */
    fun guessRayon(d: AppData, list: ShopList, name: String): String {
        if (list.isTodo) return ""
        val n = norm(name)
        d.products.firstOrNull { it.listId == list.id && norm(it.name) == n && it.rayon.isNotBlank() }
            ?.let { return it.rayon }
        d.products.filter { norm(it.name) == n && it.rayon in list.rayons }.maxByOrNull { it.lastUsed }
            ?.let { return it.rayon }
        val r = Catalog.rayonOf(list.type, name)
        return if (r != null && (list.rayons.isEmpty() || r in list.rayons)) r else "Divers"
    }

    private fun unionStores(a: List<String>, b: List<String>) =
        if (a.isEmpty() || b.isEmpty()) emptyList() else (a + b).distinct()

    fun addItem(listId: String, rawName: String, qty: String = "", stores: List<String> = emptyList()) {
        val name = rawName.trim().replaceFirstChar { it.uppercase() }
        if (name.isBlank()) return
        Store.update { d ->
            val list = d.list(listId) ?: return@update d
            // déjà dans la liste (non coché) : on ne le double pas
            val existing = d.itemsOf(listId).firstOrNull { norm(it.name) == norm(name) }
            if (existing != null) {
                return@update d.withItem(existing.id) {
                    it.copy(checked = false, checkedAt = 0, checkU = nowMs(), qty = qty.ifBlank { it.qty }, stores = unionStores(it.stores, stores),
                        recurFrom = if (it.checked) today() else it.recurFrom)
                }
            }
            // ancien article récurrent en sommeil : on le réveille
            val dormant = d.items.firstOrNull {
                it.listId == listId && !it.deleted && !it.isActive() && norm(it.name) == norm(name)
            }
            if (dormant != null) {
                return@update d.withItem(dormant.id) {
                    it.copy(dormantUntil = 0, checked = false, checkedAt = 0, checkU = nowMs(), qty = qty.ifBlank { it.qty }, stores = stores,
                        recurFrom = today())
                }
            }
            val rayon = guessRayon(d, list, name)
            val item = Item(listId = listId, name = name, rayon = rayon, qty = qty, stores = stores, addedBy = Store.me, modBy = Store.me)
            d.copy(items = d.items + item, hist = touchHist(d.hist, listId, name, rayon))
        }
    }

    private fun touchHist(hist: List<Hist>, listId: String, name: String, rayon: String): List<Hist> {
        val key = listId + "|" + norm(name)
        val cur = hist.firstOrNull { it.key == key }
        val h = if (cur != null && !cur.deleted) cur.copy(rayon = rayon.ifBlank { cur.rayon }, count = cur.count + 1, lastUsed = nowMs())
            else Hist(listId, cur?.name ?: name, rayon, (cur?.count ?: 0) + 1, nowMs(), cur?.price ?: -1.0, cur?.priceAt ?: 0,
                editedAt = if (cur != null) nowMs() else 0)
        return hist.filter { it.key != key } + h
    }

    fun toggle(itemId: String) = Store.update { d ->
        val now = nowMs()
        d.withItem(itemId) {
            if (it.checked) it.copy(checked = false, checkedAt = 0, checkU = now)
            else it.copy(checked = true, checkedAt = now, checkU = now)
        }
    }

    /** Retire les articles cochés ; les récurrents se mettent en sommeil jusqu'à leur retour. */
    fun clean(listId: String) = Store.update { d ->
        val day = today()
        d.copy(items = d.items.map {
            if (it.listId == listId && it.checked && it.isActive(day)) {
                if (it.recurDays > 0) it.copy(checked = false, checkedAt = 0, checkU = nowMs(),
                    dormantUntil = it.nextDue(), updatedAt = nowMs(), modBy = Store.me)
                else it.copy(deleted = true, updatedAt = nowMs(), modBy = Store.me)
            } else it
        })
    }

    fun saveItem(item: Item) = Store.update { d ->
        val list = d.list(item.listId)
        val hist = if (list != null) {
            val key = item.listId + "|" + norm(item.name)
            val cur = d.hist.firstOrNull { it.key == key }
            if (cur != null) d.hist.map { if (it.key == key) it.copy(name = item.name, rayon = item.rayon, deleted = false, editedAt = nowMs()) else it }
            else d.hist + Hist(item.listId, item.name, item.rayon, 1, nowMs())
        } else d.hist
        val old = d.items.firstOrNull { it.id == item.id }
        var fixed = item
        if (old != null && old.recurDays == 0 && item.recurDays > 0) {
            // récurrence activée après coup : depuis l'inscription, ou aujourd'hui si c'est déjà dépassé
            val start = old.recurFrom
            fixed = item.copy(recurFrom = if (start + item.recurDays <= today()) today() else start)
        }
        d.copy(items = d.items.map { if (it.id == item.id) fixed.copy(updatedAt = nowMs(), modBy = Store.me) else it }, hist = hist)
    }

    fun deleteItem(itemId: String) = Store.update { d -> d.withItem(itemId) { it.copy(deleted = true) } }

    fun transfer(itemId: String, toListId: String) = Store.update { d ->
        val to = d.list(toListId) ?: return@update d
        val item = d.items.firstOrNull { it.id == itemId } ?: return@update d
        val rayon = if (item.rayon in to.rayons) item.rayon else guessRayon(d, to, item.name)
        d.withItem(itemId) { it.copy(listId = toListId, rayon = rayon, stores = it.stores.filter { s -> s in to.stores }) }
            .let { it.copy(hist = touchHist(it.hist, toListId, item.name, rayon)) }
    }

    /** Suggestions pendant la saisie : historique de la liste d'abord, puis catalogue. */
    fun suggestions(d: AppData, list: ShopList, typed: String, max: Int = 10): List<String> {
        val q = norm(typed)
        val inList = d.itemsOf(list.id).filter { !it.checked }.map { norm(it.name) }.toSet()
        val out = LinkedHashMap<String, String>()
        val histL = d.products.filter { it.listId == list.id }.sortedByDescending { it.count * 1_000_000_000_000L + it.lastUsed }
        fun accept(name: String) {
            val n = norm(name)
            if (n !in inList && n !in out) out[n] = name
        }
        if (q.isEmpty()) {
            // articles fréquents de cette liste qui n'y sont pas en ce moment
            histL.filter { it.count >= 2 }.forEach { accept(it.name) }
            return out.values.take(max)
        }
        val words = q.split(" ")
        fun wordMatch(name: String): Boolean {
            val ws = norm(name).split(" ", "'", "-")
            return words.all { w -> ws.any { it.startsWith(w) } }
        }
        val cat = Catalog.products(list.type)
        histL.filter { norm(it.name).startsWith(q) }.forEach { accept(it.name) }
        cat.filter { norm(it).startsWith(q) }.sortedBy { it.length }.forEach { accept(it) }
        histL.filter { wordMatch(it.name) }.forEach { accept(it.name) }
        cat.filter { wordMatch(it) }.sortedBy { it.length }.forEach { accept(it) }
        if (q.length >= 3) cat.filter { norm(it).contains(q) }.sortedBy { it.length }.forEach { accept(it) }
        return out.values.take(max)
    }

    // ------------------------------------------------------------ prix

    /** Enregistre le prix payé pour un produit (partagé avec l'autre téléphone). */
    fun setPrice(listId: String, name: String, price: Double?, store: String? = null, alias: String? = null) = Store.update { d ->
        val key = listId + "|" + norm(name)
        val cur = d.hist.firstOrNull { it.key == key }
        val p = price ?: -1.0
        val base = cur?.copy(deleted = false)
            ?: d.list(listId)?.let { Hist(listId, name, guessRayon(d, it, name), 1, nowMs()) }
            ?: Hist(listId, name, "", 1, nowMs())
        var h = base.copy(price = p, priceAt = nowMs())
        if (store != null) h = h.copy(storePrices = if (price == null) h.storePrices - store else h.storePrices + (store to price))
        if (!alias.isNullOrBlank()) h = h.copy(aliases = (h.aliases + norm(alias)).distinct().sorted())
        d.copy(hist = d.hist.filter { it.key != key } + h)
    }

    /** Quantité numérique d'un article (« 2 », « x3 ») ; 1 sinon. */
    fun qtyCount(qty: String): Int = Regex("^x?\\s*(\\d{1,3})$").find(qty.trim().lowercase())?.groupValues?.get(1)?.toIntOrNull() ?: 1

    // ------------------------------------------------------------ mes produits

    /** Crée ou modifie un produit connu (renommage compris). */
    fun saveProduct(old: Hist?, listId: String, name: String, rayon: String, price: Double?) = Store.update { d ->
        val now = nowMs()
        var hist = d.hist
        val newKey = listId + "|" + norm(name)
        if (old != null && old.key != newKey) {
            hist = hist.map { if (it.key == old.key) it.copy(deleted = true, editedAt = now) else it }
        }
        val cur = hist.firstOrNull { it.key == newKey }
        val base = cur ?: old?.copy(listId = listId) ?: Hist(listId, name, rayon, 0, now)
        val p = price ?: -1.0
        val h = base.copy(listId = listId, name = name.trim(), rayon = rayon, deleted = false, editedAt = now,
            price = if (price != null || base.hasPrice) p else -1.0,
            priceAt = if (price != base.price.takeIf { base.hasPrice }) now else base.priceAt,
            count = maxOf(base.count, old?.count ?: 0, 2)) // compte >= 2 : proposé dans « Souvent achetés »
        d.copy(hist = hist.filter { it.key != newKey } + h)
    }

    fun deleteProduct(h: Hist) = Store.update { d ->
        d.copy(hist = d.hist.map { if (it.key == h.key) it.copy(deleted = true, editedAt = nowMs()) else it })
    }

    // ------------------------------------------------------------ achats récurrents

    /**
     * Nouvel achat récurrent : l'article est créé dans sa liste (et ses
     * magasins). S'il n'est pas à acheter tout de suite, il apparaîtra à sa
     * première échéance.
     */
    fun addRecurring(listId: String, rawName: String, days: Int, stores: List<String>, now: Boolean, qty: String = "") {
        val name = rawName.trim().replaceFirstChar { it.uppercase() }
        if (name.isBlank() || days <= 0) return
        Store.update { d ->
            val list = d.list(listId) ?: return@update d
            val day = today()
            val existing = d.items.firstOrNull { it.listId == listId && !it.deleted && norm(it.name) == norm(name) }
            val base = existing ?: Item(listId = listId, name = name, rayon = guessRayon(d, list, name), addedBy = Store.me)
            val item = base.copy(
                recurDays = days, recurFrom = day, stores = stores, qty = qty.ifBlank { base.qty },
                checked = false, checkedAt = 0, checkU = nowMs(), dormantUntil = if (now) 0 else day + days,
                updatedAt = nowMs(), modBy = Store.me,
            )
            val items = if (existing != null) d.items.map { if (it.id == item.id) item else it } else d.items + item
            d.copy(items = items, hist = touchHist(d.hist, listId, name, item.rayon))
        }
    }

    fun stopRecurring(itemId: String) = Store.update { d ->
        d.withItem(itemId) { if (it.isActive()) it.copy(recurDays = 0) else it.copy(recurDays = 0, deleted = true) }
    }

    // ------------------------------------------------------------ listes

    fun saveList(list: ShopList) = Store.update { d ->
        if (d.lists.any { it.id == list.id }) d.copy(lists = d.lists.map { if (it.id == list.id) list.copy(updatedAt = nowMs()) else it })
        else d.copy(lists = d.lists + list.copy(position = (d.lists.maxOfOrNull { it.position } ?: 0) + 1, updatedAt = nowMs()))
    }

    fun deleteList(listId: String) = Store.update { d ->
        d.copy(
            lists = d.lists.map { if (it.id == listId) it.copy(deleted = true, updatedAt = nowMs()) else it },
            items = d.items.map { if (it.listId == listId && !it.deleted) it.copy(deleted = true, updatedAt = nowMs()) else it },
        )
    }

    // ------------------------------------------------------------ agenda

    fun saveEvent(e: Event) = Store.update { d ->
        val ev = e.copy(modifiedBy = Store.me, createdBy = e.createdBy.ifBlank { Store.me }, updatedAt = nowMs())
        if (d.events.any { it.id == e.id }) d.copy(events = d.events.map { if (it.id == e.id) ev else it })
        else d.copy(events = d.events + ev)
    }

    fun deleteEvent(id: String) = Store.update { d ->
        d.copy(events = d.events.map { if (it.id == id) it.copy(deleted = true, modifiedBy = Store.me, updatedAt = nowMs()) else it })
    }

    fun renameMember(id: String, name: String) = Store.update { d ->
        d.copy(members = d.members.map { if (it.id == id) it.copy(name = name.trim(), updatedAt = nowMs()) else it })
    }
}
