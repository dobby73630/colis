package fr.cedric.famille

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.Ingredient
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Recipe
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.norm
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Repas de la semaine : plats prévus par jour, et leurs ingrédients envoyés dans les bonnes listes. */
@Composable
fun MealsScreen(onBack: () -> Unit) {
    val d by Store.data.collectAsState()
    val ctx = LocalContext.current
    var monday by remember { mutableStateOf(LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) }
    var planDay by remember { mutableStateOf<LocalDate?>(null) }
    var editRecipe by remember { mutableStateOf<Recipe?>(null) }
    val days = (0L..6L).map { monday.plusDays(it) }
    val range = monday.toEpochDay()..monday.plusDays(6).toEpochDay()
    val pending = d.menu.filter { !it.deleted && !it.sent && it.day in range }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour") }
                Text("Repas", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { monday = monday.minusWeeks(1) }) { Icon(Icons.Default.KeyboardArrowLeft, "Semaine précédente") }
                IconButton(onClick = { monday = monday.plusWeeks(1) }) { Icon(Icons.Default.KeyboardArrowRight, "Semaine suivante") }
            }
            Text("Semaine du " + monday.format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH)), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(days) { day ->
            val meals = d.menu.filter { !it.deleted && it.day == day.toEpochDay() }
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(day.format(DateTimeFormatter.ofPattern("EEEE d", Locale.FRENCH)).replaceFirstChar { it.uppercase() } +
                            (fr.cedric.famille.core.joursFeries(day.year)[day]?.let { " · $it" } ?: ""),
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { planDay = day }) { Icon(Icons.Default.Add, "Ajouter un repas") }
                    }
                    meals.forEach { m ->
                        val r = d.recipes.firstOrNull { it.id == m.recipeId }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text((r?.name ?: "?") + if (m.sent) "  ✓ ingrédients ajoutés" else "", modifier = Modifier.weight(1f).clickable { if (r != null) editRecipe = r })
                            IconButton(onClick = { Ops.unplanMeal(m.id) }) { Icon(Icons.Default.Close, "Retirer") }
                        }
                    }
                }
            }
        }
        item {
            Button(enabled = pending.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                val n = Ops.sendMenu(range)
                Toast.makeText(ctx, "$n ingrédient${if (n > 1) "s" else ""} ajouté${if (n > 1) "s" else ""} aux listes", Toast.LENGTH_LONG).show()
            }) { Text("Ajouter les ingrédients de la semaine aux listes") }
            Text("Seuls les repas pas encore envoyés sont pris. Un ingrédient déjà sur la liste n'est pas doublé.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Mes plats (${d.recipes.count { !it.deleted }})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { editRecipe = Recipe(name = "") }) { Text("Nouveau plat") }
            }
        }
        items(d.recipes.filter { !it.deleted }.sortedBy { norm(it.name) }, key = { it.id }) { r ->
            Column(Modifier.fillMaxWidth().clickable { editRecipe = r }.padding(vertical = 8.dp)) {
                Text(r.name, fontWeight = FontWeight.SemiBold)
                Text(r.ingredients.joinToString(", ") { it.name }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
    }

    planDay?.let { day ->
        AlertDialog(
            onDismissRequest = { planDay = null },
            title = { Text(day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)).replaceFirstChar { it.uppercase() }) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(d.recipes.filter { !it.deleted }.sortedBy { norm(it.name) }) { r ->
                        Text(r.name, modifier = Modifier.fillMaxWidth().clickable { Ops.planMeal(day.toEpochDay(), r.id); planDay = null }.padding(vertical = 12.dp))
                        HorizontalDivider()
                    }
                    item { TextButton(onClick = { planDay = null; editRecipe = Recipe(name = "") }) { Text("Créer un nouveau plat") } }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { planDay = null }) { Text("Fermer") } },
        )
    }
    editRecipe?.let { r -> RecipeDialog(r, onDismiss = { editRecipe = null }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeDialog(r: Recipe, onDismiss: () -> Unit) {
    val d = Store.data.value
    val lists = d.visibleLists.filter { !it.isTodo }
    var name by remember { mutableStateOf(r.name) }
    val ings = remember { mutableStateListOf<Ingredient>().apply { addAll(r.ingredients) } }
    var newIng by remember { mutableStateOf("") }
    var newList by remember { mutableStateOf(lists.firstOrNull { it.type == "super" }?.id ?: lists.firstOrNull()?.id ?: "") }

    fun guessList(n: String): String =
        d.products.filter { norm(it.name) == norm(n) }.maxByOrNull { it.count }?.listId ?: newList

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (r.name.isBlank()) "Nouveau plat" else "Plat") },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { OutlinedTextField(name, { name = it }, label = { Text("Nom du plat") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { Text("Ingrédients", fontWeight = FontWeight.SemiBold) }
                items(ings.size) { i ->
                    val ing = ings[i]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(ing.name + if (ing.qty.isNotBlank()) " · ${ing.qty}" else "")
                            Text("→ " + (d.list(ing.listId)?.name ?: "?"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable {
                                    val idx = lists.indexOfFirst { it.id == ing.listId }
                                    ings[i] = ing.copy(listId = lists[(idx + 1).mod(lists.size)].id)
                                })
                        }
                        IconButton(onClick = { ings.removeAt(i) }) { Icon(Icons.Default.Close, "Retirer") }
                    }
                }
                item {
                    OutlinedTextField(newIng, { newIng = it }, placeholder = { Text("Ajouter un ingrédient") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        lists.forEach { l -> FilterChip(newList == l.id, { newList = l.id }, label = { Text(l.name) }) }
                    }
                    OutlinedButton(enabled = newIng.isNotBlank(), onClick = {
                        val n = newIng.trim().replaceFirstChar { it.uppercase() }
                        ings.add(Ingredient(n, guessList(n)))
                        newIng = ""
                    }) { Text("Ajouter") }
                    Text("Appuie sur « → liste » d'un ingrédient pour changer sa liste.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (r.name.isNotBlank()) TextButton(onClick = { Ops.deleteRecipe(r.id); onDismiss() }) {
                        Text("Supprimer ce plat", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { Button(enabled = name.isNotBlank(), onClick = { Ops.saveRecipe(r.copy(name = name.trim(), ingredients = ings.toList())); onDismiss() }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
