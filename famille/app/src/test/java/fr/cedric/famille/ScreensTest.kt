package fr.cedric.famille

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import fr.cedric.famille.core.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class TestApp : Application()

/** Captures d'écran (clair et sombre) pour vérifier l'affichage avant chaque livraison. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = TestApp::class)
class ScreensTest {
    companion object { var seeded = false }

    @Before fun seed() {
        Store.init(ApplicationProvider.getApplicationContext())
        if (seeded) return
        seeded = true
        val bio = listOf(
            "Lait d'avoine" to "Satoriz", "Tofu nature" to "Biocoop", "Pommes Golden" to "Satoriz",
            "Pain complet aux graines et au levain naturel de seigle, tranché" to "", "Œufs plein air x6" to "Biofrais",
            "Riz basmati demi-complet" to "", "Yaourt brebis" to "Biocoop", "Chocolat noir 70 %" to "",
        )
        bio.forEach { (n, s) -> Ops.addItem("bio", n, stores = listOfNotNull(s.ifBlank { null })) }
        listOf("Lait d'avoine" to listOf(1.65, 1.80, 1.70), "Tofu nature" to listOf(2.45, 2.30, 2.60),
            "Riz basmati demi-complet" to listOf(3.90, 4.20, 3.80), "Œufs plein air x6" to listOf(3.40, 3.10, 3.20))
            .forEach { (n, ps) -> listOf("Satoriz", "Biocoop", "Biofrais").zip(ps).forEach { (st, p) -> Ops.setPrice("bio", n, p, st) } }
        Ops.saveScanned("bio", "Lait d'avoine", "3760020507350", "", "B")
        Ops.saveScanned("bio", "Chocolat noir 70 %", "3229820129488", "", "D")
        Ops.saveScanned("bio", "Biscuits épeautre", "3380380081234", "", "C")
        Store.data.value.items.firstOrNull { it.name.startsWith("Yaourt") }?.let { Ops.toggle(it.id, null) }
        Store.me = "u1"
        val now = java.time.LocalDate.now()
        Ops.saveEvent(Event(title = "Dentiste Félix", start = now.plusDays(2).atTime(14, 30).toMs(), assignee = "u1", createdBy = "u1", reminders = listOf(60)))
        Ops.saveEvent(Event(title = "Repas chez les grands-parents", start = now.plusDays(3).atStartOfDay().toMs(), allDay = true, assignee = "both", createdBy = "u1", color = 2))
        listOf("Yaourt nature x4", "Bananes", "Coca zéro 1,5 L", "Lessive").forEach { Ops.addItem("super", it) }
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        for (theme in listOf("light", "dark")) {
            Store.themeFlow.value = theme
            captureRoboImage("build/outputs/roborazzi/${name}_$theme.png") { FamilleTheme { content() } }
        }
    }

    @Test fun accueil() = shot("1_accueil") { HomeScreen(Modifier, {}, {}, {}) }
    @Test fun listeBio() = shot("2_liste_bio") { ListScreen("bio", {}) }
    @Test fun listeSuper() = shot("3_liste_super") { ListScreen("super", {}) }
    @Test fun panier() = shot("7_panier") {
        val d = Store.data.value
        val its = d.items.filter { it.listId == "bio" && !it.deleted }
        androidx.compose.material3.Surface {
            BasketContent(d, d.lists.first { it.id == "bio" }, its.filter { !it.checked }, its.filter { it.checked }, 25.0) {}
        }
    }
    @Test fun ongletListes() = shot("0_onglet_listes") { Root("lists") }
    @Test fun ongletAgenda() = shot("8_agenda") { Root("agenda") }
    @Test fun ongletTickets() = shot("9_tickets") { Root("tickets") }
    @Test fun rayons() = shot("10_rayons") { RayonsScreen("bio", "Satoriz", {}) }
    @Test fun recurrents() = shot("11_recurrents") { RecurringScreen({}) }
    @Test fun repas() = shot("12_repas") { MealsScreen({}) }
    @Test fun etat() = shot("13_etat_synchro") { StatusScreen({}) }
    @Test fun scanContinu() = shot("14_scan_continu") {
        LiveScanContent("bio", "Satoriz", camera = false, onClose = {}, initial = listOf(
            ScanEntry("3760020507350", "Lait d'avoine", "", "B", "Dans la liste · quantité 2", 2),
            ScanEntry("3229820129488", "Chocolat noir 70 %", "", "D", "Ajouté à la liste"),
            ScanEntry("2000000000001", status = "Inconnu · toucher pour le nommer", unknown = true),
            ScanEntry("3017620422003"),
        ))
    }
    @Test fun produits() = shot("4_produits") { ProductsScreen({}) }
    @Test fun reglages() = shot("5_reglages") { SettingsScreen({}, {}) }
    @Test fun budget() = shot("6_budget") { BudgetScreen({}) }
}
