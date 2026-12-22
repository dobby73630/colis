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

    fun addItem(listId: String, rawName: String, qty: String = "", stores: List<String> = emptyList(), rayonHint: String? = null) {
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
            val rayon = rayonHint?.takeIf { it in list.rayons } ?: guessRayon(d, list, name)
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

    /** Coche / décoche. Un article coché est noté comme achat (dépenses du mois). */
    fun toggle(itemId: String, store: String? = null) = Store.update { d ->
        val now = nowMs()
        val item = d.items.firstOrNull { it.id == itemId } ?: return@update d
        val list = d.list(item.listId)
        var buys = d.buys
        if (!item.checked && list != null && !list.isTodo) {
            val st = store ?: item.stores.singleOrNull() ?: ""
            val p = d.priceOf(item.listId, item.name, st.ifBlank { null }) ?: -1.0
            buys = buys + Buy(item.id + "@" + now, item.id, today(), item.listId, st, item.name, qtyCount(item.qty), p, Store.me)
        } else if (item.checked) {
            // décoché : on annule l'achat noté au moment du cochage
            buys = buys.map { if (it.itemId == itemId && !it.deleted && it.id == itemId + "@" + item.checkedAt) it.copy(deleted = true, updatedAt = now) else it }
        }
        d.withItem(itemId) {
            if (it.checked) it.copy(checked = false, checkedAt = 0, checkU = now)
            else it.copy(checked = true, checkedAt = now, checkU = now)
        }.copy(buys = buys)
    }

    // ------------------------------------------------------------ annuler

    private fun undoable(label: String, f: (AppData) -> AppData) {
        val before = Store.data.value
        Store.update(f)
        val after = Store.data.value
        val changed = before.items.filter { b -> after.items.firstOrNull { it.id == b.id } != b }
        if (changed.isNotEmpty()) Store.undo.value = Undo(label, changed, nowMs())
    }

    /** Remet les articles touchés par la dernière action dans leur état d'avant. */
    fun undo() {
        val u = Store.undo.value ?: return
        Store.undo.value = null
        val now = nowMs()
        Store.update { d ->
            val ids = u.items.associateBy { it.id }
            d.copy(items = d.items.map { cur ->
                ids[cur.id]?.copy(updatedAt = now, checkU = now, modBy = Store.me) ?: cur
            })
        }
    }

    /** Retire les articles cochés ; les récurrents se mettent en sommeil jusqu'à leur retour. */
    fun clean(listId: String) = undoable("Liste nettoyée") { d ->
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

    fun deleteItem(itemId: String) = undoable("Article supprimé") { d -> d.withItem(itemId) { it.copy(deleted = true) } }

    fun transfer(itemId: String, toListId: String) = undoable("Article transféré") { d ->
        val to = d.list(toListId) ?: return@undoable d
        val item = d.items.firstOrNull { it.id == itemId } ?: return@undoable d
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
        // l'achat noté aujourd'hui pour ce produit prend ce prix
        val day = today()
        val buys = if (price == null) d.buys else d.buys.map {
            if (!it.deleted && it.day == day && it.listId == listId && norm(it.name) == norm(name) && (store == null || it.store == store || it.store.isBlank()))
                it.copy(price = price, updatedAt = nowMs()) else it
        }
        d.copy(hist = d.hist.filter { it.key != key } + h, buys = buys)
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

    // ------------------------------------------------------------ budget

    fun setBudget(v: Double) = Store.update { d -> d.copy(shared = Shared(v, nowMs())) }

    /** Dépenses d'un mois (prix de l'achat, sinon dernier prix connu). */
    fun spending(d: AppData, ym: java.time.YearMonth): List<Pair<Buy, Double>> {
        val from = ym.atDay(1).toEpochDay()
        val to = ym.atEndOfMonth().toEpochDay()
        return d.buys.filter { !it.deleted && it.day in from..to }.map { b ->
            val unit = if (b.price >= 0) b.price else d.priceOf(b.listId, b.name, b.store.ifBlank { null }) ?: 0.0
            b to unit * b.qty
        }
    }

    // ------------------------------------------------------------ repas

    fun saveRecipe(r: Recipe) = Store.update { d ->
        val nr = r.copy(updatedAt = nowMs())
        if (d.recipes.any { it.id == r.id }) d.copy(recipes = d.recipes.map { if (it.id == r.id) nr else it })
        else d.copy(recipes = d.recipes + nr)
    }

    fun deleteRecipe(id: String) = Store.update { d ->
        d.copy(recipes = d.recipes.map { if (it.id == id) it.copy(deleted = true, updatedAt = nowMs()) else it })
    }

    fun planMeal(day: Long, recipeId: String) = Store.update { d -> d.copy(menu = d.menu + MenuEntry(day = day, recipeId = recipeId)) }

    fun unplanMeal(id: String) = Store.update { d ->
        d.copy(menu = d.menu.map { if (it.id == id) it.copy(deleted = true, updatedAt = nowMs()) else it })
    }

    /** Ingrédients des repas prévus (pas encore envoyés) -> listes de courses. Retourne le nombre d'articles. */
    fun sendMenu(days: LongRange): Int {
        val d = Store.data.value
        val todo = d.menu.filter { !it.deleted && !it.sent && it.day in days }
        val ings = todo.flatMap { m -> d.recipes.firstOrNull { it.id == m.recipeId && !it.deleted }?.ingredients.orEmpty() }
        ings.forEach { addItem(it.listId, it.name, it.qty) }
        Store.update { dd -> dd.copy(menu = dd.menu.map { if (todo.any { t -> t.id == it.id }) it.copy(sent = true, updatedAt = nowMs()) else it }) }
        return ings.size
    }

    // ------------------------------------------------------------ restauration

    /**
     * Remet les données d'une sauvegarde : tout ce qu'elle contient redevient
     * la version la plus récente, et ce qui a été créé depuis est supprimé.
     */
    fun restore(b: AppData) = Store.update { d ->
        val now = nowMs()
        val bi = b.items.map { it.copy(updatedAt = now, checkU = now) }
        val bl = b.lists.map { it.copy(updatedAt = now) }
        val be = b.events.map { it.copy(updatedAt = now) }
        AppData(
            members = b.members.map { it.copy(updatedAt = now) },
            lists = bl + d.lists.filter { c -> bl.none { it.id == c.id } }.map { it.copy(deleted = true, updatedAt = now) },
            items = bi + d.items.filter { c -> bi.none { it.id == c.id } }.map { it.copy(deleted = true, updatedAt = now) },
            hist = b.hist.map { it.copy(editedAt = now) } + d.hist.filter { c -> b.hist.none { it.key == c.key } }.map { it.copy(deleted = true, editedAt = now) },
            events = be + d.events.filter { c -> be.none { it.id == c.id } }.map { it.copy(deleted = true, updatedAt = now) },
            buys = b.buys.map { it.copy(updatedAt = now) } + d.buys.filter { c -> b.buys.none { it.id == c.id } }.map { it.copy(deleted = true, updatedAt = now) },
            recipes = b.recipes.map { it.copy(updatedAt = now) } + d.recipes.filter { c -> b.recipes.none { it.id == c.id } }.map { it.copy(deleted = true, updatedAt = now) },
            menu = b.menu.map { it.copy(updatedAt = now) } + d.menu.filter { c -> b.menu.none { it.id == c.id } }.map { it.copy(deleted = true, updatedAt = now) },
            shared = b.shared.copy(updatedAt = now),
        )
    }

    /** Rendez-vous importés d'un calendrier (.ics) ; un même rendez-vous n'est pas importé deux fois. */
    fun importEvents(events: List<Event>) = Store.update { d ->
        val ids = d.events.map { it.id }.toSet()
        d.copy(events = d.events + events.filter { it.id !in ids }.map { it.copy(createdBy = Store.me, modifiedBy = Store.me) })
    }

    // ------------------------------------------------------------ produits scannés

    /** Enregistre un produit scanné (code-barres, vignette, Nutri-Score) dans Mes produits de la liste. */
    fun saveScanned(listId: String, name: String, code: String, thumb: String, nutri: String) = Store.update { d ->
        val list = d.list(listId) ?: return@update d
        val key = listId + "|" + norm(name)
        val cur = d.hist.firstOrNull { it.key == key }
        val h = (cur ?: Hist(listId, name, guessRayon(d, list, name), 1, nowMs())).copy(
            barcode = code, thumb = thumb.ifBlank { cur?.thumb ?: "" }, nutri = nutri.ifBlank { cur?.nutri ?: "" },
            deleted = false, editedAt = nowMs(),
        )
        d.copy(hist = d.hist.filter { it.key != key } + h)
    }

    /** Scan « ajouter » : ajoute l'article, ou +1 s'il est déjà dans la liste. Renvoie la quantité. */
    fun scanAdd(listId: String, name: String, store: String?): Int {
        val open = Store.data.value.itemsOf(listId).firstOrNull { !it.checked && norm(it.name) == norm(name) }
        if (open == null) { addItem(listId, name, stores = listOfNotNull(store)); return 1 }
        val n = qtyCount(open.qty) + 1
        saveItem(open.copy(qty = n.toString()))
        return n
    }

    /** Retire une unité ajoutée par erreur au scan (supprime l'article à 1). */
    fun scanRemove(listId: String, name: String) {
        val open = Store.data.value.itemsOf(listId).firstOrNull { !it.checked && norm(it.name) == norm(name) } ?: return
        val n = qtyCount(open.qty)
        if (n <= 1) Store.update { d -> d.withItem(open.id) { it.copy(deleted = true) } }
        else saveItem(open.copy(qty = (n - 1).toString()))
    }

    /** Scan « dans le caddie » : coche l'article de la liste (ou l'ajoute coché s'il n'y était pas). */
    fun scanCheck(listId: String, name: String, store: String?): Boolean {
        val d0 = Store.data.value
        val open = d0.itemsOf(listId).firstOrNull { !it.checked && norm(it.name) == norm(name) }
        if (open != null) { toggle(open.id, store); return true }
        addItem(listId, name, stores = listOfNotNull(store))
        Store.data.value.itemsOf(listId).firstOrNull { !it.checked && norm(it.name) == norm(name) }?.let { toggle(it.id, store) }
        return false
    }

    /** Produits scannés d'une liste, les plus achetés d'abord. */
    fun scannedProducts(d: AppData, listId: String) =
        d.products.filter { it.listId == listId && (it.barcode.isNotBlank() || it.thumb.isNotBlank()) }
            .sortedWith(compareByDescending<Hist> { it.count }.thenBy { norm(it.name) })

    // ------------------------------------------------------------ ordre des rayons et des produits

    /** Ordre des rayons de la liste (store = null) ou d'un magasin précis. */
    fun setRayonOrder(listId: String, store: String?, rayons: List<String>) = Store.update { d ->
        d.copy(lists = d.lists.map { l ->
            if (l.id != listId) l
            else if (store == null) l.copy(rayons = rayons, updatedAt = nowMs())
            else l.copy(storeRayons = l.storeRayons + (store to rayons), updatedAt = nowMs())
        })
    }

    /** Renomme un rayon partout (liste, magasins, articles, produits). new = "" : supprime le rayon (articles en Divers). */
    fun renameRayon(listId: String, old: String, new: String) = Store.update { d ->
        val now = nowMs()
        val target = new.trim()
        fun conv(rs: List<String>) = if (target.isEmpty()) rs.filter { it != old } else rs.map { if (it == old) target else it }.distinct()
        val to = target.ifEmpty { "Divers" }
        d.copy(
            lists = d.lists.map { l ->
                if (l.id != listId) l else l.copy(
                    rayons = conv(l.rayons).let { if (target.isEmpty() && "Divers" !in it) it + "Divers" else it },
                    storeRayons = l.storeRayons.mapValues { conv(it.value) }, updatedAt = now,
                )
            },
            items = d.items.map { if (it.listId == listId && it.rayon == old) it.copy(rayon = to, updatedAt = now) else it },
            hist = d.hist.map { if (it.listId == listId && it.rayon == old) it.copy(rayon = to, editedAt = now) else it },
        )
    }

    /** Un magasin reprend l'ordre commun de la liste. */
    fun resetStoreRayons(listId: String, store: String) = Store.update { d ->
        d.copy(lists = d.lists.map { l -> if (l.id == listId) l.copy(storeRayons = l.storeRayons - store, updatedAt = nowMs()) else l })
    }

    /** Ordre des produits dans un rayon (noms dans l'ordre voulu). */
    fun setProductOrder(listId: String, rayon: String, names: List<String>) = Store.update { d ->
        val now = nowMs()
        var hist = d.hist
        names.forEachIndexed { i, name ->
            val key = listId + "|" + norm(name)
            val cur = hist.firstOrNull { it.key == key }
            val h = (cur ?: Hist(listId, name, rayon, 0, now)).copy(ord = i + 1, rayon = rayon, editedAt = now, deleted = false)
            hist = hist.filter { it.key != key } + h
        }
        d.copy(hist = hist)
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
