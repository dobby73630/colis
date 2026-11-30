package fr.cedric.famille.core

/**
 * Base de produits de départ, par type de liste et par rayon. La saisie
 * prédictive s'enrichit ensuite de tout ce que vous ajoutez (historique).
 */
object Catalog {

    private val FL = """Pommes|Poires|Bananes|Oranges|Clémentines|Mandarines|Citrons|Citrons verts|Pamplemousse|Kiwis|Raisin|Fraises|Framboises|Myrtilles|Cerises|Abricots|Pêches|Nectarines|Prunes|Melon|Pastèque|Ananas|Mangue|Avocats|Fruits de la passion|Grenade|Figues|Tomates|Tomates cerises|Concombre|Courgettes|Aubergines|Poivrons|Carottes|Pommes de terre|Patates douces|Oignons|Oignons rouges|Échalotes|Ail|Poireaux|Céleri|Céleri-rave|Navets|Radis|Betteraves|Panais|Potimarron|Butternut|Courge|Brocoli|Chou-fleur|Chou|Chou rouge|Choux de Bruxelles|Chou kale|Épinards|Salade|Laitue|Mâche|Roquette|Endives|Champignons|Haricots verts|Petits pois|Fenouil|Asperges|Artichauts|Maïs|Gingembre|Persil|Coriandre|Basilic|Ciboulette|Menthe|Thym|Romarin|Pousses d'épinard|Germes de soja"""

    private val VRAC = """Flocons d'avoine|Muesli|Granola|Lentilles vertes|Lentilles corail|Pois chiches|Haricots rouges|Haricots blancs|Quinoa|Boulgour|Riz basmati|Riz complet|Riz rond|Semoule|Millet|Sarrasin|Polenta|Amandes|Noix|Noisettes|Noix de cajou|Pistaches|Graines de courge|Graines de tournesol|Graines de chia|Graines de lin|Sésame|Raisins secs|Abricots secs|Dattes|Figues sèches|Pruneaux|Cranberries séchées|Pépites de chocolat|Farine T65|Farine T80|Farine de sarrasin|Farine de riz|Sucre de canne|Sucre complet|Pâtes en vrac|Café en grains|Thé en vrac|Tisane"""

    private val CREM_VEG = """Lait d'avoine|Lait d'amande|Lait de soja|Lait de riz|Lait de coco|Boisson coco|Yaourt soja|Yaourt coco|Dessert soja|Crème soja|Crème d'avoine|Crème de coco|Margarine|Fromage végétal|Skyr végétal"""

    private val CREM = """Lait|Lait demi-écrémé|Lait entier|Beurre|Beurre demi-sel|Crème fraîche|Crème liquide|Yaourts|Yaourts nature|Yaourts aux fruits|Fromage blanc|Petits suisses|Skyr|Kéfir|Lait fermenté|Desserts lactés|Compotes|Mozzarella|Burrata|Feta|Parmesan|Comté|Emmental râpé|Gruyère|Beaufort|Reblochon|Tomme|Raclette|Chèvre|Brie|Camembert|Roquefort|Mascarpone|Ricotta|Fromage à tartiner"""

    private val OEUFS = """Œufs|Œufs bio|Œufs plein air"""

    private val BOUL = """Pain|Pain complet|Pain aux céréales|Baguette|Pain de mie|Pain sans gluten|Brioche|Croissants|Pains au chocolat|Galettes de riz|Biscottes|Pain des fleurs|Wraps|Tortillas|Pains burger|Crackers"""

    private val FRAIS_BIO = """Tofu|Tofu fumé|Tofu soyeux|Tempeh|Seitan|Steaks végétaux|Galettes végétales|Houmous|Tapenade|Taboulé|Falafels|Pâtes fraîches|Gnocchis|Raviolis|Pâte feuilletée|Pâte brisée|Soupe fraîche|Gaspacho|Jambon|Blanc de poulet|Saumon fumé|Lardons"""

    private val EPI_SALEE = """Pâtes|Spaghetti|Penne|Coquillettes|Tagliatelles|Lasagnes|Riz|Couscous|Purée en flocons|Lentilles en conserve|Pois chiches en conserve|Haricots verts en conserve|Maïs en conserve|Tomates pelées|Coulis de tomate|Concentré de tomate|Sauce tomate|Pesto|Thon|Sardines|Maquereaux|Soupe|Bouillon|Bouillon de légumes|Huile d'olive|Huile de colza|Huile de tournesol|Vinaigre|Vinaigre balsamique|Moutarde|Mayonnaise|Ketchup|Sauce soja|Tamari|Miso|Sel|Poivre|Épices|Curry|Cumin|Paprika|Curcuma|Herbes de Provence|Levure|Levure maltée|Olives|Cornichons|Câpres|Chips|Crackers apéritif|Biscuits apéritif|Cacahuètes|Algues"""

    private val EPI_SUCREE = """Sucre|Sucre glace|Miel|Sirop d'érable|Sirop d'agave|Confiture|Pâte à tartiner|Purée d'amande|Purée de cacahuète|Chocolat noir|Chocolat au lait|Chocolat pâtissier|Cacao en poudre|Biscuits|Petits beurres|Cookies|Gâteaux|Madeleines|Barres de céréales|Compote en gourde|Levure chimique|Sucre vanillé|Vanille|Farine|Fécule de maïs|Bonbons"""

    private val PDEJ = """Céréales|Corn flakes|Café|Café moulu|Capsules de café|Dosettes de café|Thé|Thé vert|Chicorée|Chocolat en poudre|Jus d'orange|Pain d'épices|Biscuits petit-déjeuner"""

    private val BOISSONS = """Eau|Eau gazeuse|Eau plate|Jus de fruits|Jus de pomme|Jus de raisin|Sirop|Limonade|Kombucha|Soda|Coca|Thé glacé|Bière|Vin rouge|Vin blanc|Rosé|Cidre|Champagne"""

    private val SURG = """Légumes surgelés|Épinards surgelés|Haricots verts surgelés|Petits pois surgelés|Frites|Poêlée de légumes|Fruits rouges surgelés|Glaces|Pizza surgelée|Poisson pané|Filets de poisson surgelés|Steaks hachés surgelés|Glaçons"""

    private val HYG = """Papier toilette|Mouchoirs|Coton|Cotons-tiges|Dentifrice|Brosses à dents|Fil dentaire|Gel douche|Savon|Shampoing|Après-shampoing|Déodorant|Crème hydratante|Crème solaire|Rasoirs|Mousse à raser|Serviettes hygiéniques|Tampons|Protège-slips|Pansements|Lingettes"""

    private val ENTRETIEN = """Liquide vaisselle|Pastilles lave-vaisselle|Sel lave-vaisselle|Liquide de rinçage|Lessive|Adoucissant|Détachant|Vinaigre blanc|Bicarbonate|Savon noir|Nettoyant multi-surfaces|Nettoyant WC|Gel WC|Javel|Éponges|Lavettes|Sacs poubelle|Papier essuie-tout|Film alimentaire|Papier aluminium|Papier cuisson|Sacs congélation|Ampoules|Piles|Allumettes|Bougies"""

    private val BOUCH = """Poulet|Blancs de poulet|Cuisses de poulet|Escalopes de dinde|Bœuf|Steaks hachés|Rôti de bœuf|Bavette|Porc|Côtes de porc|Rôti de porc|Filet mignon|Saucisses|Chipolatas|Merguez|Agneau|Veau|Viande hachée"""

    private val POISS = """Saumon|Pavés de saumon|Cabillaud|Colin|Truite|Crevettes|Moules|Thon frais|Dorade|Bar|Sole|Surimi"""

    private val CHARC = """Jambon blanc|Jambon cru|Saucisson|Chorizo|Rosette|Lardons|Bacon|Pâté|Rillettes|Blanc de dinde|Knackis|Quiche|Pizza fraîche|Pâte à pizza|Pâte feuilletée|Pâte brisée|Taboulé|Houmous|Salade composée|Pâtes fraîches|Raviolis|Gnocchis|Tofu|Galettes végétales"""

    private val BEBE = """Couches|Lingettes bébé|Lait bébé|Petits pots|Compotes bébé"""
    private val MAISON = """Piles|Ampoules|Sacs de congélation|Boîtes de conservation|Vaisselle jetable|Serviettes en papier"""
    private val ANIMAUX = """Croquettes chat|Croquettes chien|Pâtée chat|Pâtée chien|Litière|Friandises animaux"""

    // ------------------------------------------------------------ Picard

    private val P_APERO = """Mini-feuilletés|Gougères|Mini-pizzas|Verrines|Toasts apéritifs|Mini-quiches|Samoussas|Nems|Accras"""
    private val P_ENTREES = """Escargots|Feuilletés|Soupe surgelée|Velouté|Bouchées à la reine|Tartes salées"""
    private val P_VIANDES = """Steaks hachés|Émincés de poulet|Filets de poulet|Nuggets|Cordons bleus|Boulettes de bœuf|Escalopes viennoises|Rôti|Cuisses de canard|Viande hachée"""
    private val P_POISSONS = """Filets de cabillaud|Filets de saumon|Colin|Crevettes|Noix de Saint-Jacques|Poisson pané|Moules|Calamars|Fruits de mer|Pavés de saumon"""
    private val P_LEGUMES = """Haricots verts|Épinards|Petits pois|Brocolis|Poêlée de légumes|Légumes pour soupe|Ratatouille|Champignons|Frites|Pommes de terre sautées|Pommes noisettes|Purée|Gratin dauphinois|Galettes de légumes|Oignons émincés|Herbes surgelées|Ail surgelé|Échalotes surgelées|Riz cuisiné|Pâtes cuisinées|Wok de légumes"""
    private val P_PLATS = """Lasagnes|Hachis parmentier|Gratin|Risotto|Paëlla|Couscous|Tajine|Curry|Wok|Plat cuisiné|Raviolis|Gnocchis|Tartiflette|Croque-monsieur|Galettes|Crêpes salées|Plats végétariens"""
    private val P_PIZZAS = """Pizza|Pizza margherita|Pizza 4 fromages|Quiche lorraine|Tarte flambée|Feuilleté"""
    private val P_PAINS = """Baguettes|Pains précuits|Croissants|Pains au chocolat|Brioche|Pains burger|Pain de mie"""
    private val P_DESSERTS = """Glaces|Bâtonnets glacés|Sorbet|Cônes glacés|Bûche|Tarte aux pommes|Tarte au citron|Fondants au chocolat|Macarons|Profiteroles|Moelleux|Crêpes|Gaufres|Mousse au chocolat|Fruits rouges|Framboises|Mangue en morceaux|Smoothie"""

    private fun p(s: String) = s.split("|").map { it.trim() }.filter { it.isNotEmpty() }

    private val bio: LinkedHashMap<String, List<String>> = linkedMapOf(
        "Fruits et légumes" to p(FL),
        "Vrac" to p(VRAC),
        "Crèmerie végétale" to p(CREM_VEG),
        "Crèmerie et fromages" to p(CREM),
        "Œufs" to p(OEUFS),
        "Boulangerie" to p(BOUL),
        "Frais" to p(FRAIS_BIO),
        "Épicerie salée" to p(EPI_SALEE),
        "Épicerie sucrée" to p(EPI_SUCREE),
        "Petit-déjeuner" to p(PDEJ),
        "Boissons" to p(BOISSONS),
        "Surgelés" to p(SURG),
        "Hygiène et beauté" to p(HYG),
        "Entretien" to p(ENTRETIEN),
        "Divers" to emptyList(),
    )

    private val superm: LinkedHashMap<String, List<String>> = linkedMapOf(
        "Fruits et légumes" to p(FL),
        "Boucherie et volaille" to p(BOUCH),
        "Poissonnerie" to p(POISS),
        "Charcuterie et traiteur" to p(CHARC),
        "Crèmerie" to p(CREM) + p(CREM_VEG),
        "Œufs" to p(OEUFS),
        "Boulangerie" to p(BOUL),
        "Petit-déjeuner" to p(PDEJ),
        "Épicerie salée" to p(EPI_SALEE) + p(VRAC).filter { "Farine" !in it && "Sucre" !in it },
        "Épicerie sucrée" to p(EPI_SUCREE),
        "Boissons" to p(BOISSONS),
        "Surgelés" to p(SURG),
        "Hygiène et beauté" to p(HYG),
        "Bébé" to p(BEBE),
        "Entretien" to p(ENTRETIEN),
        "Maison" to p(MAISON),
        "Animaux" to p(ANIMAUX),
        "Divers" to emptyList(),
    )

    private val picard: LinkedHashMap<String, List<String>> = linkedMapOf(
        "Apéritifs" to p(P_APERO),
        "Entrées" to p(P_ENTREES),
        "Viandes" to p(P_VIANDES),
        "Poissons et fruits de mer" to p(P_POISSONS),
        "Légumes et accompagnements" to p(P_LEGUMES),
        "Plats cuisinés" to p(P_PLATS),
        "Pizzas et tartes" to p(P_PIZZAS),
        "Pains et viennoiseries" to p(P_PAINS),
        "Desserts et glaces" to p(P_DESSERTS),
        "Divers" to emptyList(),
    )

    private fun table(type: String) = when (type) {
        ListType.BIO -> bio
        ListType.PICARD -> picard
        ListType.TODO -> linkedMapOf()
        else -> superm
    }

    fun defaultRayons(type: String): List<String> = table(type).keys.toList()

    fun products(type: String): List<String> = table(type).values.flatten().distinct()

    fun rayonOf(type: String, name: String): String? {
        val n = norm(name)
        val t = table(type)
        for ((r, ps) in t) if (ps.any { norm(it) == n }) return r
        // pluriel / singulier
        for ((r, ps) in t) if (ps.any { norm(it).trimEnd('s', 'x') == n.trimEnd('s', 'x') }) return r
        // premier mot (ex. « Yaourts à la vanille » → Yaourts)
        val first = n.split(" ").firstOrNull() ?: return null
        for ((r, ps) in t) if (ps.any { norm(it).split(" ").first().trimEnd('s') == first.trimEnd('s') }) return r
        return null
    }

    val TYPE_LABELS = linkedMapOf(
        ListType.BIO to "Magasin bio",
        ListType.SUPER to "Supermarché",
        ListType.PICARD to "Surgelés (Picard)",
        ListType.AUTRE to "Autre magasin",
        ListType.TODO to "Choses à faire",
    )
}
