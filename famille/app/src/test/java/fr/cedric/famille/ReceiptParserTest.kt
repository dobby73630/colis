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
}
