package fr.cedric.famille

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import fr.cedric.famille.core.ListType
import fr.cedric.famille.core.ShopList
import fr.cedric.famille.core.Store

val Green = Color(0xFF1E7A4C)

private val Light = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F1E9),
    onPrimaryContainer = Color(0xFF14583A),
    secondary = Color(0xFF1F5FA8),
    background = Color(0xFFF6F7F5),
    onBackground = Color(0xFF1A1D1A),
    surface = Color(0xFFF6F7F5),
    onSurface = Color(0xFF1A1D1A),
    surfaceVariant = Color(0xFFEEF0ED),
    onSurfaceVariant = Color(0xFF5C635D),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    outline = Color(0xFFAEB5AE),
    outlineVariant = Color(0xFFE4E7E3),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF5CC28D),
    onPrimary = Color(0xFF00391F),
    primaryContainer = Color(0xFF1D3328),
    onPrimaryContainer = Color(0xFF9FE0BD),
    secondary = Color(0xFF7FB0E8),
    background = Color(0xFF121513),
    onBackground = Color(0xFFE8ECE8),
    surface = Color(0xFF121513),
    onSurface = Color(0xFFE8ECE8),
    surfaceVariant = Color(0xFF262B27),
    onSurfaceVariant = Color(0xFFA3ABA4),
    surfaceContainerLow = Color(0xFF1C201D),
    surfaceContainer = Color(0xFF1C201D),
    surfaceContainerHigh = Color(0xFF232824),
    outline = Color(0xFF5E665F),
    outlineVariant = Color(0xFF2C322E),
    error = Color(0xFFF2B8B5),
)

@Composable
fun isDark(): Boolean {
    val mode by Store.themeFlow.collectAsState()
    return when (mode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
}

@Composable
fun FamilleTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isDark()) Dark else Light) {
        // fond et couleur de texte pour tous les écrans (sinon texte noir en thème sombre)
        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background, content = content)
    }
}

/** Couleurs des listes : (clair, sombre). */
val LIST_COLORS = listOf(
    Color(0xFF1E7A4C) to Color(0xFF5CC28D), // vert
    Color(0xFF1F5FA8) to Color(0xFF7FB0E8), // bleu
    Color(0xFFB85C00) to Color(0xFFF0A45A), // orange
    Color(0xFF6B4FA0) to Color(0xFFB9A2E6), // violet
    Color(0xFF00796B) to Color(0xFF5FCFC0), // turquoise
    Color(0xFFB0306A) to Color(0xFFF08DB8), // rose
)

/** Couleur du bandeau d'une liste : assez foncée pour du texte blanc, en clair comme en sombre. */
@Composable
fun listHeaderColor(l: ShopList): Color {
    val c = LIST_COLORS[l.color.mod(LIST_COLORS.size)].first
    return if (isDark()) androidx.compose.ui.graphics.lerp(c, Color.Black, 0.28f) else c
}

@Composable
fun listColor(l: ShopList): Color {
    val c = LIST_COLORS[l.color.mod(LIST_COLORS.size)]
    return if (isDark()) c.second else c.first
}

fun defaultColor(type: String) = when (type) {
    ListType.BIO -> 0
    ListType.PICARD -> 1
    ListType.SUPER -> 2
    ListType.TODO -> 3
    else -> 4
}

/** Couleur d'une personne : u1 bleu, u2 orange. */
@Composable
fun memberColor(id: String): Color = when (id) {
    "u1" -> if (isDark()) Color(0xFF7FB0E8) else Color(0xFF1F5FA8)
    "u2" -> if (isDark()) Color(0xFFF0A45A) else Color(0xFFB85C00)
    else -> if (isDark()) Color(0xFF5CC28D) else Green
}

/** Couleurs au choix pour les rendez-vous : (clair, sombre, nom). */
val EVENT_COLORS = listOf(
    Triple(Color(0xFF1F5FA8), Color(0xFF7FB0E8), "Bleu"),
    Triple(Color(0xFFB85C00), Color(0xFFF0A45A), "Orange"),
    Triple(Color(0xFF1E7A4C), Color(0xFF5CC28D), "Vert"),
    Triple(Color(0xFF6B4FA0), Color(0xFFB9A2E6), "Violet"),
    Triple(Color(0xFFB3261E), Color(0xFFF2908A), "Rouge"),
    Triple(Color(0xFFB0306A), Color(0xFFF08DB8), "Rose"),
    Triple(Color(0xFF00796B), Color(0xFF5FCFC0), "Turquoise"),
    Triple(Color(0xFF8A6D00), Color(0xFFE6C760), "Jaune"),
    Triple(Color(0xFF5C635D), Color(0xFFA3ABA4), "Gris"),
)

/** Couleur d'un rendez-vous : celle choisie, sinon celle de la personne. */
@Composable
fun eventColor(e: fr.cedric.famille.core.Event): Color =
    if (e.color in EVENT_COLORS.indices) EVENT_COLORS[e.color].let { if (isDark()) it.second else it.first }
    else memberColor(e.assignee)


/** Nom raccourci pour les titres (1re ligne, 40 caractères au plus). */
fun short(s: String, max: Int = 40): String {
    val first = s.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""
    val more = s.trim().lines().count { it.isNotBlank() } > 1
    return if (first.length > max) first.take(max - 2) + "…" else if (more) "$first…" else first
}
