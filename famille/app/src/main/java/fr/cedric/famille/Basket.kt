package fr.cedric.famille

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.*

/** Coût estimé d'un panier dans un magasin donné. */
data class StoreBasket(val store: String, val total: Double, val priced: Int, val missing: Int)

object Basket {
    /** Prix d'un article dans un magasin : prix relevé dans ce magasin, sinon rien. */
    fun storePrice(d: AppData, listId: String, name: String, store: String): Double? {
        val n = norm(name)
        return d.hist.firstOrNull { !it.deleted && it.listId == listId && norm(it.name) == n }?.storePrices?.get(store)
    }

    /** Compare le panier (articles restants) entre les magasins de la liste. */
    fun compare(d: AppData, list: ShopList, items: List<Item>): List<StoreBasket> =
        list.stores.map { st ->
            var tot = 0.0; var ok = 0; var miss = 0
            for (it in items) {
                val p = storePrice(d, list.id, it.name, st)
                if (p == null) miss++ else { ok++; tot += p * Ops.qtyCount(it.qty) }
            }
            StoreBasket(st, tot, ok, miss)
        }.sortedWith(compareByDescending<StoreBasket> { it.priced }.thenBy { it.total })
}

private fun eur(v: Double) = formatPrice(v) + " €"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BasketSheet(
    d: AppData, list: ShopList, open: List<Item>, done: List<Item>, budget: Double,
    onBudget: (Double) -> Unit, onClose: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose) { BasketContent(d, list, open, done, budget, onBudget) }
}

@Composable
fun BasketContent(d: AppData, list: ShopList, open: List<Item>, done: List<Item>, budget: Double, onBudget: (Double) -> Unit) {
    val all = open + done
    fun est(it: Item) = d.priceOf(list.id, it.name, it.stores.singleOrNull())?.let { p -> p * Ops.qtyCount(it.qty) }
    val total = all.sumOf { est(it) ?: 0.0 }
    val spent = done.sumOf { est(it) ?: 0.0 }
    val noPrice = all.filter { est(it) == null }
    var budgetTxt by remember { mutableStateOf(if (budget > 0) formatPrice(budget) else "") }
    val cmp = if (list.stores.size >= 2) Basket.compare(d, list, all) else emptyList()

    run {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text("Panier ${list.name}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Estimé", eur(total), Modifier.weight(1f))
                    Stat("Déjà pris", eur(spent), Modifier.weight(1f))
                    Stat("Reste", eur(total - spent), Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Text("Budget pour ce panier", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        budgetTxt, { budgetTxt = it; onBudget(parsePrice(it) ?: 0.0) }, singleLine = true,
                        suffix = { Text("€") }, placeholder = { Text("ex. 120") }, modifier = Modifier.width(140.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    )
                    Spacer(Modifier.width(12.dp))
                    if (budget > 0) {
                        val r = budget - total
                        Text(
                            if (r >= 0) "Marge ${eur(r)}" else "Dépassement ${eur(-r)}",
                            color = if (r >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (budget > 0 && total > 0) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (total / budget).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = if (total > budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
                if (cmp.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text("Comparer les magasins", fontWeight = FontWeight.SemiBold)
                    Text("Avec les prix relevés en cochant ou sur les tickets.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val maxP = cmp.maxOf { it.priced }
                    val best = if (maxP > 0) cmp.filter { it.priced == maxP }.minByOrNull { it.total } else null
                    cmp.forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (c == best) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(c.store + if (c == best) "  · le moins cher" else "", fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (c.missing == 0) "Tous les prix connus" else "${c.priced} prix connus, ${c.missing} manquants",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(if (c.priced > 0) eur(c.total) else "—", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Article par article", fontWeight = FontWeight.SemiBold)
                }
            }
            if (cmp.isNotEmpty()) items(all.filter { a -> list.stores.any { Basket.storePrice(d, list.id, a.name, it) != null } }, key = { it.id }) { a ->
                val prices = list.stores.mapNotNull { st -> Basket.storePrice(d, list.id, a.name, st)?.let { st to it } }
                val min = prices.minOfOrNull { it.second }
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    Text(
                        prices.joinToString("   ") { (st, p) -> (if (p == min && prices.size > 1) "✓ " else "") + "${short(st, 12)} ${eur(p)}" },
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
            if (noPrice.isNotEmpty()) item {
                Spacer(Modifier.height(14.dp))
                Text("Sans prix (${noPrice.size})", fontWeight = FontWeight.SemiBold)
                Text(
                    "Le prix s'enregistre quand tu coches l'article, ou en lisant le ticket de caisse.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(noPrice.joinToString(" · ") { short(it.name, 24) }, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, m: Modifier) {
    Column(m.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(10.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
