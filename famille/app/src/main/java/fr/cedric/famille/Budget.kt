package fr.cedric.famille

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.euros
import fr.cedric.famille.core.norm
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Dépenses du mois, par liste et par magasin, budget mensuel et comparateur de prix. */
@Composable
fun BudgetScreen(onBack: () -> Unit) {
    val d by Store.data.collectAsState()
    var month by remember { mutableStateOf(YearMonth.now()) }
    var editBudget by remember { mutableStateOf(false) }
    val sp = Ops.spending(d, month)
    val total = sp.sumOf { it.second }
    val budget = d.shared.budget
    val byPlace = sp.groupBy { (b, _) ->
        val l = d.list(b.listId)?.name ?: "Autre"
        if (b.store.isNotBlank()) "$l › ${b.store}" else l
    }.mapValues { e -> e.value.sumOf { it.second } }.toList().sortedByDescending { it.second }
    val months = (0..5).map { month.minusMonths(it.toLong()) }.reversed().map { m -> m to Ops.spending(d, m).sumOf { it.second } }
    val noPrice = sp.count { it.second == 0.0 }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
                Text("Dépenses", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Default.KeyboardArrowLeft, "Mois précédent") }
                IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.now()) { Icon(Icons.Default.KeyboardArrowRight, "Mois suivant") }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)).replaceFirstChar { it.uppercase() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("~" + euros(total), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    if (budget > 0) {
                        val r = (total / budget).toFloat().coerceIn(0f, 1f)
                        Bar(r, if (total > budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Text(
                            if (total <= budget) "Reste ~" + euros(budget - total) + " sur un budget de " + euros(budget)
                            else "Budget de " + euros(budget) + " dépassé de ~" + euros(total - budget),
                            fontSize = 13.sp,
                        )
                    }
                    TextButton(onClick = { editBudget = true }) { Text(if (budget > 0) "Modifier le budget mensuel" else "Fixer un budget mensuel") }
                    if (noPrice > 0) Text("$noPrice achat${if (noPrice > 1) "s" else ""} sans prix connu (non compté${if (noPrice > 1) "s" else ""}).",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Text("6 derniers mois", fontWeight = FontWeight.Bold)
            val max = (months.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)
            Row(Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                months.forEach { (m, v) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (v > 0) "${v.toInt()}" else "", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.fillMaxWidth().height((80 * v / max).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(4.dp))
                            .background(if (m == month) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))
                        Text(m.format(DateTimeFormatter.ofPattern("MMM", Locale.FRENCH)).take(4), fontSize = 11.sp)
                    }
                }
            }
        }
        if (byPlace.isNotEmpty()) item { Text("Par magasin", fontWeight = FontWeight.Bold) }
        items(byPlace) { (place, v) ->
            Column {
                Row { Text(place, modifier = Modifier.weight(1f)); Text("~" + euros(v), fontWeight = FontWeight.SemiBold) }
                Bar((v / total.coerceAtLeast(1.0)).toFloat(), MaterialTheme.colorScheme.secondary)
            }
        }
        val cmp = comparisons(d)
        if (cmp.isNotEmpty()) {
            item { Spacer(Modifier.height(4.dp)); Text("Où c'est le moins cher", fontWeight = FontWeight.Bold) }
            items(cmp) { (name, prices) ->
                Column {
                    Text(name, fontWeight = FontWeight.SemiBold)
                    Text(prices.joinToString("  ·  ") { (st, p) -> String.format(Locale.FRENCH, "%s %.2f €", st, p) } +
                        "  → " + prices.first().first, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    if (editBudget) {
        var txt by remember { mutableStateOf(if (budget > 0) budget.toInt().toString() else "") }
        AlertDialog(
            onDismissRequest = { editBudget = false },
            title = { Text("Budget courses mensuel") },
            text = {
                Column {
                    OutlinedTextField(txt, { txt = it }, singleLine = true, suffix = { Text("€") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text("Une notification prévient à 80 % puis à 100 %. Vide = pas de budget.", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { Button(onClick = { Ops.setBudget(parsePrice(txt) ?: 0.0); editBudget = false }) { Text("Enregistrer") } },
            dismissButton = { TextButton(onClick = { editBudget = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun Bar(r: Float, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(r.coerceIn(0f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
    }
}

/** Produits dont on connaît le prix dans au moins deux magasins, du moins cher au plus cher. */
fun comparisons(d: AppData): List<Pair<String, List<Pair<String, Double>>>> =
    d.products.filter { it.storePrices.size >= 2 }
        .map { h -> h.name to h.storePrices.toList().sortedBy { it.second } }
        .filter { it.second.first().second < it.second.last().second }
        .sortedBy { norm(it.first) }

/** Alerte budget : à 80 % et à 100 %, une seule fois par mois. */
object BudgetAlert {
    fun check(ctx: Context, d: AppData) {
        val b = d.shared.budget
        if (b <= 0) return
        val m = YearMonth.now()
        val total = Ops.spending(d, m).sumOf { it.second }
        val prefs = ctx.getSharedPreferences("budget", Context.MODE_PRIVATE)
        for (level in listOf(100, 80)) {
            if (total >= b * level / 100.0) {
                val key = "$m-$level"
                if (prefs.getBoolean(key, false)) return
                prefs.edit().putBoolean(key, true).putBoolean("$m-80", true).apply()
                Notifs.show(ctx, ("budget$key").hashCode(), Notifs.CH_SHOP,
                    if (level == 100) "Budget courses dépassé" else "80 % du budget courses atteint",
                    "~${euros(total)} dépensés ce mois-ci sur ${euros(b)}", tab = "lists")
                return
            }
        }
    }
}
