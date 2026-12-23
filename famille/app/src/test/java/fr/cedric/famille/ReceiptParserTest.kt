package fr.cedric.famille

import org.junit.Assert.assertEquals
import org.junit.Test

/** Lecture des tickets : plusieurs mises en page d'enseignes. */
class ReceiptParserTest {
    private fun one(rows: List<String>, label: String): Parsed =
        ReceiptParser.parse(rows).firstOrNull { it.label.equals(label, ignoreCase = true) }
            ?: error("« $label » non trouvé dans " + ReceiptParser.parse(rows).joinToString { it.label })

    @Test fun satoriz() {
        val rows = listOf(
            "QTE PU € PP €", "20 un BOISSON RIZ NAT 1.60 32.00", "1 un VIN ROUGE BORDE 8.25 8.25", "(Remise de -15.82%)",
            "0.882 kg POMME ROYAL GAL 2.60 2.29", "1 /un BIO BIS EPEAUTR 3.05 3.05", "2 un TORTILLA WRAP 3 2.75 5.50",
            "Client N 1 217.72", "Total Ttc 217.72€", "Carte Bancaire 217.72€", "5.50 % 170.30 9.37",
        )
        assertEquals(5, ReceiptParser.parse(rows).size)
        one(rows, "BOISSON RIZ NAT").let { assertEquals(20.0, it.qty, 0.001); assertEquals(1.60, it.unitPrice, 0.001); assertEquals(32.0, it.total, 0.001) }
        one(rows, "POMME ROYAL GAL").let { assertEquals("kg", it.unit); assertEquals(0.882, it.qty, 0.001); assertEquals(2.60, it.unitPrice, 0.001) }
        one(rows, "TORTILLA WRAP 3").let { assertEquals(2.0, it.qty, 0.001); assertEquals(2.75, it.unitPrice, 0.001) }
    }

    @Test fun leclerc() {
        val rows = listOf(
            "E.LECLERC CHAMBERY", "YAOURT NATURE X4 1,85 € 1", "OEUFS PLEIN AIR X6 2,40 € 1", "2 x 1,20",
            "BANANES 1,48 € 2", "0,740 kg x 2,00 €/kg", "SOUS TOTAL 5,73 €", "TOTAL 5,73 €", "CB 5,73",
        )
        assertEquals(3, ReceiptParser.parse(rows).size)
        one(rows, "YAOURT NATURE X4").let { assertEquals(1.85, it.unitPrice, 0.001) }
        one(rows, "OEUFS PLEIN AIR X6").let { assertEquals(2.0, it.qty, 0.001); assertEquals(1.20, it.unitPrice, 0.001) }
        one(rows, "BANANES").let { assertEquals("kg", it.unit); assertEquals(0.740, it.qty, 0.001); assertEquals(2.00, it.unitPrice, 0.001) }
    }

    @Test fun carrefour() {
        val rows = listOf(
            "LAIT DEMI ECREME 1L 1,05", "PAIN DE MIE 1.99 A", "COCA ZERO 1,5L 3,80", "2 X 1,90", "REMISE IMMEDIATE -0,50",
            "TOTAL A PAYER 6,34", "ESPECES 10,00", "RENDU 3,66",
        )
        assertEquals(3, ReceiptParser.parse(rows).size)
        one(rows, "COCA ZERO 1,5L").let { assertEquals(2.0, it.qty, 0.001); assertEquals(1.90, it.unitPrice, 0.001) }
        one(rows, "PAIN DE MIE").let { assertEquals(1.99, it.unitPrice, 0.001) }
    }

    @Test fun biocoop() {
        val rows = listOf("Qté Désignation P.U. Montant", "2 Tofu nature 200g 2,45 4,90", "0,512 kg Pommes Golden 3,90 2,00", "TOTAL 6,90")
        assertEquals(2, ReceiptParser.parse(rows).size)
        one(rows, "Tofu nature 200g").let { assertEquals(2.0, it.qty, 0.001); assertEquals(2.45, it.unitPrice, 0.001) }
        one(rows, "Pommes Golden").let { assertEquals("kg", it.unit); assertEquals(3.90, it.unitPrice, 0.001) }
    }

    @Test fun picard() {
        val rows = listOf("1 HARICOTS VERTS EXTRA FINS 3,95 €", "2 X FILETS DE CABILLAUD 7,50 € 15,00 €", "TOTAL 18,95 €")
        assertEquals(2, ReceiptParser.parse(rows).size)
        one(rows, "FILETS DE CABILLAUD").let { assertEquals(2.0, it.qty, 0.001); assertEquals(7.50, it.unitPrice, 0.001) }
        one(rows, "HARICOTS VERTS EXTRA FINS").let { assertEquals(3.95, it.unitPrice, 0.001) }
    }

    @Test fun ligneDecoupee() {
        // ticket penché : le prix tombe sur la rangée suivante
        val rows = listOf("CAFE PEROU DEME", "7.25 7.25")
        one(rows, "CAFE PEROU DEME").let { assertEquals(7.25, it.unitPrice, 0.001) }
    }

    @Test fun biocoopDrumettaz() {
        // vrai ticket Biocoop Drumettaz du 23/12/2026 (code TVA entre parenthèses, lignes « Qte : » et « 4 x 2.70 Eur »)
        val rows = listOf(
            "Biocoop Drumettaz", "750 Rte des Vernes", "73420 Drumettaz", "TICKET DE VENTE", "Euro (TVA)",
            "1 OEUFS AU LAIT BREBIS 2X * 2.03 (02)", "Remise de -30.00% sur 2.90 Eur",
            "4 PURÉE POMME DE TERRE FL * 10.80 (02)", "4 x 2.70 Eur",
            "1 PÂTE FEUILLETÉE SANS GL * 3.30 (02)", "1 PÂTE FEUILLETÉE SANS GL * 3.30 (02)",
            "1 BREBIS FLEURS LPAST 25% * 8.43 (02)", "Qte : 0.280 kg x 30.10 Eur/kg",
            "1 PECORINO AFFINE ENV 1.7 * 14.29 (02)", "Qte : 0.346 kg x 41.30 Eur/kg",
            "1 MASCARPONE SANS LACTOSE * 4.00 (02)", "1 MASCARPONE SANS LACTOSE * 4.00 (02)",
            "6 THON LISTAO AU NATUREL * 17.94 (02)", "6 x 2.99 Eur",
            "1 NOISETTE CHOC LAIT EQUI 3.80 (02)", "Qte : 0.128 kg x 29.70 Eur/kg",
            "1 CORIANDRE BOTTE * 2.15 (20)",
            "Nombre de lignes : 11", "Vous avez obtenu 0.87 Euro de remise", "soit 1.16% de votre panier",
            "HT TVA TTC", "(02) TVA 5.50% 68.14 3.75 71.89", "(20) TVA 20.00% 1.79 0.36 2.15", "TOTAL 69.93 4.11 74.04",
            "CARTE BLEUE 74.04", "TOTAL (Euro) 74.04", "Mercredi 23/12/2026 à 14:07:00", "Ticket N° 261223010180",
            "Caisse N° 01", "Hote(sse) : RYAN", "(NF-525) B0108 jRvJ MAGIC 25.16.ADH",
        )
        val p = ReceiptParser.parse(rows)
        assertEquals(p.joinToString { it.label }, 11, p.size)
        assertEquals(74.04, p.sumOf { it.total }, 0.01)
        one(rows, "OEUFS AU LAIT BREBIS 2X").let { assertEquals(2.03, it.unitPrice, 0.001) }
        one(rows, "PURÉE POMME DE TERRE FL").let { assertEquals(4.0, it.qty, 0.001); assertEquals(2.70, it.unitPrice, 0.001) }
        one(rows, "BREBIS FLEURS LPAST 25%").let { assertEquals("kg", it.unit); assertEquals(0.280, it.qty, 0.001); assertEquals(30.10, it.unitPrice, 0.001); assertEquals(8.43, it.total, 0.001) }
        one(rows, "THON LISTAO AU NATUREL").let { assertEquals(6.0, it.qty, 0.001); assertEquals(2.99, it.unitPrice, 0.001) }
        one(rows, "NOISETTE CHOC LAIT EQUI").let { assertEquals(29.70, it.unitPrice, 0.001) }
        one(rows, "CORIANDRE BOTTE").let { assertEquals(2.15, it.unitPrice, 0.001) }
    }

    /** Rangée simulée : chaque morceau de texte placé à une position x (fraction de la largeur). */
    private fun row(y: Float, vararg parts: Pair<Float, String>): OcrRow {
        val ws = parts.flatMap { (x, t) ->
            var cx = x
            t.split(" ").filter { it.isNotBlank() }.map { w -> OcrWord(w, cx, cx + w.length * 0.02f).also { cx += (w.length + 1) * 0.02f } }
        }
        return OcrRow(ws, y)
    }

    @Test fun parColonnes() {
        // quantité | article | total | code TVA, comme le ticket Biocoop
        val rows = listOf(
            row(0.1f, 0.05f to "1", 0.10f to "OEUFS AU LAIT BREBIS 2X *", 0.70f to "2.03", 0.82f to "(02)"),
            row(0.12f, 0.12f to "Remise de -30.00% sur 2.90 Eur"),
            row(0.14f, 0.05f to "4", 0.10f to "PURÉE POMME DE TERRE FL *", 0.68f to "10.80", 0.82f to "(02)"),
            row(0.16f, 0.12f to "4 x 2.70 Eur"),
            row(0.18f, 0.05f to "1", 0.10f to "BREBIS FLEURS LPAST 25% *", 0.70f to "8.43", 0.82f to "(02)"),
            row(0.20f, 0.12f to "Qte : 0.280 kg x 30.10 Eur/kg"),
            row(0.22f, 0.05f to "6", 0.10f to "THON LISTAO AU NATUREL *", 0.68f to "17.94", 0.82f to "(02)"),
            row(0.24f, 0.12f to "6 x 2.99 Eur"),
            row(0.26f, 0.05f to "1", 0.10f to "CORIANDRE BOTTE *", 0.70f to "2.15", 0.82f to "(20)"),
        )
        val ws = rows.flatMap { it.words }
        val a = ws.minOf { it.x0 }; val b = ws.maxOf { it.x1 }
        val f = { x: Float -> (x - a) / (b - a) }
        val tpl = ColTemplate(listOf(f(0.08f), f(0.66f), f(0.80f)), listOf(ColRole.QTY, ColRole.LABEL, ColRole.TOTAL, ColRole.IGNORE))
        val p = ReceiptParser.parseColumns(rows, tpl, a, b)
        assertEquals(p.joinToString { it.label }, 5, p.size)
        assertEquals(41.35, p.sumOf { it.total }, 0.01)
        p.first { it.label.startsWith("PURÉE") }.let { assertEquals(4.0, it.qty, 0.001); assertEquals(2.70, it.unitPrice, 0.001) }
        p.first { it.label.startsWith("BREBIS") }.let { assertEquals("kg", it.unit); assertEquals(30.10, it.unitPrice, 0.001) }
        p.first { it.label.startsWith("THON") }.let { assertEquals(6.0, it.qty, 0.001); assertEquals(2.99, it.unitPrice, 0.001) }
        // la disposition se retient et se relit
        assertEquals(tpl.roles, ColTemplate.decode(tpl.encode())!!.roles)
    }

    @Test fun associationPrudente() {
        val prods = listOf("Lait d'avoine", "Pommes Golden", "Tofu nature", "Yaourt brebis", "Thon au naturel")
            .map { fr.cedric.famille.core.Hist("bio", it, "", 1, 0L) }
        assertEquals(null, ReceiptParser.match("OEUFS AU LAIT BREBIS 2X", prods, emptyList()))
        assertEquals(null, ReceiptParser.match("PUREE POMME DE TERRE FL", prods, emptyList()))
        assertEquals(null, ReceiptParser.match("BREBIS FLEURS LPAST 25%", prods, emptyList()))
        assertEquals("Thon au naturel", ReceiptParser.match("THON LISTAO AU NATUREL", prods, emptyList())?.first)
        assertEquals("Coriandre", ReceiptParser.match("CORIANDRE BOTTE", emptyList(), listOf("Coriandre", "Carottes"))?.first)
    }
}
