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
    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    @Test fun ticketColonnes() {
        val lines = listOf("1" to ("OEUFS AU LAIT BREBIS 2X *" to "2.03"), "" to ("Remise de -30.00% sur 2.90 Eur" to ""),
            "4" to ("PUREE POMME DE TERRE FL *" to "10.80"), "" to ("4 x 2.70 Eur" to ""),
            "1" to ("BREBIS FLEURS LPAST 25% *" to "8.43"), "" to ("Qte : 0.280 kg x 30.10 Eur/kg" to ""),
            "6" to ("THON LISTAO AU NATUREL *" to "17.94"), "" to ("6 x 2.99 Eur" to ""), "1" to ("CORIANDRE BOTTE *" to "2.15"))
        val bmp = android.graphics.Bitmap.createBitmap(600, 700, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp); c.drawColor(0xFFF4F4F0.toInt())
        val pt = android.graphics.Paint().apply { color = 0xFF222222.toInt(); textSize = 20f; typeface = android.graphics.Typeface.MONOSPACE }
        val rows = lines.mapIndexed { i, (q, lp) ->
            val y = 60f + i * 36f
            if (q.isNotBlank()) c.drawText(q, 30f, y, pt)
            c.drawText(lp.first, 60f, y, pt)
            if (lp.second.isNotBlank()) { c.drawText(lp.second, 440f, y, pt); c.drawText("(02)", 520f, y, pt) }
            val ws = mutableListOf<OcrWord>()
            if (q.isNotBlank()) ws += OcrWord(q, 30f / 600, 42f / 600)
            var x = 60f
            lp.first.split(" ").forEach { w -> ws += OcrWord(w, x / 600, (x + w.length * 12) / 600); x += (w.length + 1) * 12 }
            if (lp.second.isNotBlank()) { ws += OcrWord(lp.second, 440f / 600, 500f / 600); ws += OcrWord("(02)", 520f / 600, 568f / 600) }
            OcrRow(ws, (y - 6) / 700)
        }
        shot("15_ticket_colonnes") { ReceiptScreen(Modifier, demo = bmp to rows) }
    }
    // ---- grand texte (réglage d'affichage du téléphone de Cédric)
    @Config(fontScale = 1.3f) @Test fun grandTexteScan() = shot("20_grand_texte_scan") {
        LiveScanContent("bio", "Biocoop", camera = false, onClose = {}, initial = listOf(
            ScanEntry("3760020507350", "Poudre cacao pur (Biocoop)", "", "A", "Pas dans la liste : ajouté et coché"),
            ScanEntry("2000000000001", status = "Inconnu · toucher pour le nommer", unknown = true)))
    }
    @Config(fontScale = 1.3f) @Test fun grandTexteListe() = shot("21_grand_texte_liste") { ListScreen("bio", {}) }
    @Config(fontScale = 1.3f) @Test fun grandTexteAccueil() = shot("22_grand_texte_accueil") { Root("lists") }
    @Config(fontScale = 1.3f) @Test fun grandTexteAgenda() = shot("23_grand_texte_agenda") { Root("agenda") }
    @Config(fontScale = 1.3f) @Test fun grandTextePanier() = shot("24_grand_texte_panier") {
        val d = Store.data.value
        val its = d.items.filter { it.listId == "bio" && !it.deleted }
        androidx.compose.material3.Surface { BasketContent(d, d.lists.first { it.id == "bio" }, its.filter { !it.checked }, its.filter { it.checked }, 25.0) {} }
    }
    @Config(fontScale = 1.3f) @Test fun grandTexteReglages() = shot("25_grand_texte_reglages") { SettingsScreen({}, {}) }
    @Test fun produits() = shot("4_produits") { ProductsScreen({}) }
    @Test fun reglages() = shot("5_reglages") { SettingsScreen({}, {}) }
    @Test fun budget() = shot("6_budget") { BudgetScreen({}) }
}
