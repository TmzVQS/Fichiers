package app.fichiers.content

import java.text.Normalizer

/**
 * CLIP ne comprend que l'anglais : on traduit la recherche mot à mot avec un glossaire des sujets
 * de photos courants (sans Internet). Articles et petits mots retirés, pluriels ramenés au singulier,
 * couleurs placées avant le nom (« voiture rouge » → « red car »). Les mots inconnus restent tels quels.
 */
object FrenchQuery {

    private val STOP = setOf("le", "la", "les", "l", "un", "une", "des", "de", "du", "d", "au", "aux", "et", "ou", "a", "à",
        "mon", "ma", "mes", "ton", "ta", "tes", "son", "sa", "ses", "notre", "nos", "votre", "vos", "leur", "leurs",
        "ce", "cet", "cette", "ces", "qui", "que", "photo", "photos", "image", "images", "y")

    private val PREP = mapOf("en" to "in", "avec" to "with", "sur" to "on", "dans" to "in", "sous" to "under", "devant" to "in front of",
        "derrière" to "behind", "près" to "near", "pres" to "near", "sans" to "without", "pendant" to "during", "entre" to "between")

    private val COLORS = mapOf(
        "rouge" to "red", "bleu" to "blue", "bleue" to "blue", "vert" to "green", "verte" to "green", "jaune" to "yellow",
        "orange" to "orange", "violet" to "purple", "violette" to "purple", "rose" to "pink", "noir" to "black", "noire" to "black",
        "blanc" to "white", "blanche" to "white", "gris" to "gray", "grise" to "gray", "marron" to "brown", "brun" to "brown",
        "brune" to "brown", "doré" to "golden", "dorée" to "golden", "argenté" to "silver", "beige" to "beige", "turquoise" to "turquoise",
    )

    private val ADJ = mapOf(
        "grand" to "big", "grande" to "big", "petit" to "small", "petite" to "small", "vieux" to "old", "vieille" to "old",
        "ancien" to "old", "ancienne" to "old", "nouveau" to "new", "nouvelle" to "new", "beau" to "beautiful", "belle" to "beautiful",
        "joli" to "pretty", "jolie" to "pretty", "sombre" to "dark", "clair" to "bright", "claire" to "bright", "flou" to "blurry",
        "floue" to "blurry", "drôle" to "funny", "souriant" to "smiling", "souriante" to "smiling", "heureux" to "happy",
        "heureuse" to "happy", "triste" to "sad", "mignon" to "cute", "mignonne" to "cute", "enneigé" to "snowy", "enneigée" to "snowy",
        "ensoleillé" to "sunny", "ensoleillée" to "sunny", "nuageux" to "cloudy", "mouillé" to "wet", "illuminé" to "illuminated",
        "nocturne" to "night", "aérien" to "aerial", "aérienne" to "aerial", "sauvage" to "wild", "fleuri" to "flowery",
    )

    private val NOUNS = mapOf(
        // Animaux
        "chien" to "dog", "chiot" to "puppy", "chat" to "cat", "chaton" to "kitten", "oiseau" to "bird", "poisson" to "fish",
        "cheval" to "horse", "chevaux" to "horses", "vache" to "cow", "mouton" to "sheep", "chèvre" to "goat", "cochon" to "pig",
        "poule" to "chicken", "canard" to "duck", "lapin" to "rabbit", "hamster" to "hamster", "souris" to "mouse", "écureuil" to "squirrel",
        "renard" to "fox", "loup" to "wolf", "ours" to "bear", "lion" to "lion", "tigre" to "tiger", "éléphant" to "elephant",
        "girafe" to "giraffe", "singe" to "monkey", "zèbre" to "zebra", "dauphin" to "dolphin", "baleine" to "whale", "requin" to "shark",
        "tortue" to "turtle", "serpent" to "snake", "lézard" to "lizard", "grenouille" to "frog", "papillon" to "butterfly",
        "abeille" to "bee", "araignée" to "spider", "insecte" to "insect", "cerf" to "deer", "biche" to "deer", "cygne" to "swan",
        "mouette" to "seagull", "pigeon" to "pigeon", "perroquet" to "parrot", "hibou" to "owl", "chouette" to "owl", "aigle" to "eagle",
        "pingouin" to "penguin", "manchot" to "penguin", "animal" to "animal", "animaux" to "animals", "méduse" to "jellyfish",
        // Musique et spectacles
        "chanteur" to "singer", "chanteuse" to "singer", "chanteurs" to "singers", "micro" to "microphone", "microphone" to "microphone",
        "scène" to "stage", "musicien" to "musician", "musicienne" to "musician", "musiciens" to "musicians", "batterie" to "drums",
        "violon" to "violin", "danseur" to "dancer", "danseuse" to "dancer", "disque" to "record", "vinyle" to "vinyl record",
        "trompette" to "trumpet", "saxophone" to "saxophone", "orchestre" to "orchestra", "public" to "audience",
        // Personnes
        "personne" to "person", "gens" to "people", "homme" to "man", "femme" to "woman", "enfant" to "child", "enfants" to "children",
        "costume" to "suit", "cravate" to "tie", "veste" to "jacket", "maillot" to "swimsuit", "uniforme" to "uniform",
        "déguisement" to "costume", "pull" to "sweater", "jean" to "jeans", "écharpe" to "scarf", "bonnet" to "beanie",
        "bébé" to "baby", "garçon" to "boy", "fille" to "girl", "famille" to "family", "ami" to "friend", "amis" to "friends",
        "couple" to "couple", "groupe" to "group of people", "foule" to "crowd", "selfie" to "selfie", "portrait" to "portrait",
        "visage" to "face", "sourire" to "smile", "main" to "hand", "mains" to "hands", "pied" to "foot", "pieds" to "feet",
        "yeux" to "eyes", "cheveux" to "hair", "barbe" to "beard", "mariée" to "bride", "marié" to "groom",
        // Nature et paysages
        "plage" to "beach", "mer" to "sea", "océan" to "ocean", "vague" to "wave", "vagues" to "waves", "sable" to "sand",
        "montagne" to "mountain", "montagnes" to "mountains", "colline" to "hill", "forêt" to "forest", "bois" to "woods",
        "arbre" to "tree", "arbres" to "trees", "fleur" to "flower", "fleurs" to "flowers", "tulipe" to "tulip",
        "tournesol" to "sunflower", "herbe" to "grass", "prairie" to "meadow", "champ" to "field", "jardin" to "garden",
        "parc" to "park", "lac" to "lake", "rivière" to "river", "fleuve" to "river", "cascade" to "waterfall", "chute" to "waterfall",
        "île" to "island", "désert" to "desert", "volcan" to "volcano", "grotte" to "cave", "falaise" to "cliff", "rocher" to "rock",
        "pierre" to "stone", "neige" to "snow", "glace" to "ice", "glacier" to "glacier", "ciel" to "sky", "nuage" to "cloud",
        "nuages" to "clouds", "soleil" to "sun", "lune" to "moon", "étoile" to "star", "étoiles" to "stars", "arc-en-ciel" to "rainbow",
        "orage" to "storm", "éclair" to "lightning", "pluie" to "rain", "brouillard" to "fog", "coucher" to "sunset",
        "lever" to "sunrise", "crépuscule" to "dusk", "aube" to "dawn", "paysage" to "landscape", "nature" to "nature",
        "feuille" to "leaf", "feuilles" to "leaves", "automne" to "autumn", "hiver" to "winter", "été" to "summer", "printemps" to "spring",
        "vignes" to "vineyard", "vigne" to "vineyard", "campagne" to "countryside", "mont" to "mountain",
        // Ville et lieux
        "ville" to "city", "rue" to "street", "route" to "road", "pont" to "bridge", "immeuble" to "building", "bâtiment" to "building",
        "maison" to "house", "château" to "castle", "église" to "church", "cathédrale" to "cathedral", "temple" to "temple",
        "mosquée" to "mosque", "tour" to "tower", "monument" to "monument", "statue" to "statue", "musée" to "museum",
        "place" to "square", "marché" to "market", "magasin" to "shop", "boutique" to "shop", "restaurant" to "restaurant",
        "café" to "coffee", "bar" to "bar", "hôtel" to "hotel", "gare" to "train station", "aéroport" to "airport", "port" to "harbor",
        "stade" to "stadium", "école" to "school", "bureau" to "office", "cuisine" to "kitchen", "chambre" to "bedroom",
        "salon" to "living room", "salle" to "room", "piscine" to "swimming pool", "terrasse" to "terrace", "balcon" to "balcony",
        "fenêtre" to "window", "porte" to "door", "escalier" to "stairs", "toit" to "roof", "village" to "village", "phare" to "lighthouse",
        "fontaine" to "fountain", "graffiti" to "graffiti", "nuit" to "night", "intérieur" to "indoor", "extérieur" to "outdoor",
        // Transports
        "voiture" to "car", "auto" to "car", "camion" to "truck", "bus" to "bus", "train" to "train",
        "métro" to "subway", "tram" to "tram", "tramway" to "tram", "vélo" to "bicycle", "moto" to "motorcycle", "scooter" to "scooter",
        "avion" to "airplane", "hélicoptère" to "helicopter", "bateau" to "boat", "voilier" to "sailboat", "navire" to "ship",
        "kayak" to "kayak", "trottinette" to "scooter", "tracteur" to "tractor", "taxi" to "taxi",
        // Nourriture
        "nourriture" to "food", "repas" to "meal", "plat" to "dish", "assiette" to "plate", "pizza" to "pizza", "burger" to "burger",
        "hamburger" to "hamburger", "frites" to "fries", "pâtes" to "pasta", "riz" to "rice", "sushi" to "sushi", "salade" to "salad",
        "soupe" to "soup", "pain" to "bread", "baguette" to "baguette", "croissant" to "croissant", "fromage" to "cheese",
        "viande" to "meat", "steak" to "steak", "poulet" to "chicken meat", "oeuf" to "egg", "œuf" to "egg", "oeufs" to "eggs",
        "œufs" to "eggs", "fruit" to "fruit", "fruits" to "fruits", "pomme" to "apple", "banane" to "banana", "fraise" to "strawberry",
        "fraises" to "strawberries", "cerise" to "cherry", "raisin" to "grapes", "citron" to "lemon", "légume" to "vegetable",
        "légumes" to "vegetables", "tomate" to "tomato", "carotte" to "carrot", "gâteau" to "cake", "tarte" to "pie",
        "dessert" to "dessert", "chocolat" to "chocolate", "bonbon" to "candy", "biscuit" to "cookie", "crêpe" to "crepe",
        "crêpes" to "crepes", "vin" to "wine", "bière" to "beer", "cocktail" to "cocktail", "boisson" to "drink", "thé" to "tea",
        "petit-déjeuner" to "breakfast", "déjeuner" to "lunch", "dîner" to "dinner", "pique-nique" to "picnic", "barbecue" to "barbecue",
        "bouteille" to "bottle", "verre" to "glass", "tasse" to "cup",
        // Objets
        "livre" to "book", "livres" to "books", "téléphone" to "phone", "ordinateur" to "computer", "clavier" to "keyboard",
        "écran" to "screen", "télévision" to "television", "télé" to "television", "appareil" to "camera", "montre" to "watch",
        "lunettes" to "glasses", "sac" to "bag", "valise" to "suitcase", "chaussure" to "shoe", "chaussures" to "shoes",
        "vêtement" to "clothing", "vêtements" to "clothes", "robe" to "dress", "chemise" to "shirt", "pull" to "sweater",
        "manteau" to "coat", "chapeau" to "hat", "casquette" to "cap", "bijou" to "jewelry", "bague" to "ring", "collier" to "necklace",
        "jouet" to "toy", "jouets" to "toys", "peluche" to "teddy bear", "ballon" to "ball", "balle" to "ball", "guitare" to "guitar",
        "piano" to "piano", "musique" to "music", "instrument" to "musical instrument", "lampe" to "lamp", "bougie" to "candle",
        "table" to "table", "chaise" to "chair", "canapé" to "sofa", "lit" to "bed", "miroir" to "mirror", "horloge" to "clock",
        "tableau" to "painting", "dessin" to "drawing", "affiche" to "poster", "carte" to "map", "billet" to "ticket",
        "document" to "document", "documents" to "documents", "papier" to "paper", "facture" to "invoice", "reçu" to "receipt",
        "ticket" to "receipt", "lettre" to "letter", "texte" to "text", "écriture" to "handwriting", "note" to "note", "notes" to "notes",
        "tableau blanc" to "whiteboard", "capture" to "screenshot", "carte d'identité" to "id card", "passeport" to "passport",
        "code" to "qr code", "plante" to "plant", "plantes" to "plants", "vase" to "vase", "drapeau" to "flag", "parapluie" to "umbrella",
        "tente" to "tent", "feu" to "fire", "feux" to "fireworks", "voiture de sport" to "sports car",
        // Activités et moments
        "anniversaire" to "birthday", "fête" to "party", "mariage" to "wedding", "noël" to "christmas", "sapin" to "christmas tree",
        "cadeau" to "gift", "cadeaux" to "gifts", "concert" to "concert", "spectacle" to "show", "festival" to "festival",
        "vacances" to "vacation", "voyage" to "travel", "randonnée" to "hiking", "camping" to "camping", "ski" to "skiing",
        "natation" to "swimming", "baignade" to "swimming", "surf" to "surfing", "football" to "soccer", "foot" to "soccer",
        "rugby" to "rugby", "tennis" to "tennis", "basket" to "basketball", "course" to "running", "sport" to "sport",
        "match" to "match", "danse" to "dancing", "jeu" to "game", "jeux" to "games", "travail" to "work", "réunion" to "meeting",
        "lecture" to "reading", "pêche" to "fishing", "plongée" to "diving",
        "feu d'artifice" to "fireworks", "halloween" to "halloween", "pâques" to "easter",
    )

    private fun strip(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    // Recherche aussi sans accents (« foret » trouve « forêt »)
    private val nounsPlain = NOUNS.entries.associate { strip(it.key.trim()) to it.value }
    private val colorsPlain = COLORS.entries.associate { strip(it.key) to it.value }
    private val adjPlain = ADJ.entries.associate { strip(it.key) to it.value }

    private fun lookup(map: Map<String, String>, plain: Map<String, String>, w: String): String? {
        map[w]?.let { return it }
        val p = strip(w)
        plain[p]?.let { return it }
        // Pluriels : « chiens », « châteaux », « chevaux »
        if (p.endsWith("s") && p.length > 3) plain[p.dropLast(1)]?.let { return it }
        if (p.endsWith("x") && p.length > 3) {
            plain[p.dropLast(1)]?.let { return it }
            if (p.endsWith("aux")) plain[p.dropLast(3) + "al"]?.let { return it }
        }
        if (p.endsWith("es") && p.length > 4) plain[p.dropLast(2)]?.let { return it }
        return null
    }

    /** Au moins un mot du glossaire dans la recherche. */
    fun knows(query: String): Boolean {
        val q = query.lowercase().replace('’', '\'').trim()
        return NOUNS.containsKey(q) || q.split(Regex("[\\s,;.!?'\"]+")).any { it.isNotBlank() && it !in STOP &&
            (lookup(NOUNS, nounsPlain, it) ?: lookup(COLORS, colorsPlain, it) ?: lookup(ADJ, adjPlain, it)) != null }
    }

    /** Recherche en français → texte anglais pour CLIP (« a photo of … »). */
    fun toEnglish(query: String): String {
        val q = query.lowercase().replace('’', '\'').trim()
        // Expressions de plusieurs mots d'abord
        var rest = " $q "
        val phrases = mutableListOf<String>()
        for ((fr, en) in NOUNS.entries.filter { it.key.contains(' ') || it.key.contains('\'') || it.key.contains('-') }.sortedByDescending { it.key.length }) {
            val k = " ${fr.trim()} "
            if (rest.contains(k)) { phrases += en; rest = rest.replace(k, " ") }
        }
        if (rest.contains(" coucher de soleil ")) { phrases += "sunset"; rest = rest.replace(" coucher de soleil ", " ") }
        if (rest.contains(" lever de soleil ")) { phrases += "sunrise"; rest = rest.replace(" lever de soleil ", " ") }
        val words = rest.split(Regex("[\\s,;.!?'\"]+")).filter { it.isNotBlank() && it !in STOP }
        val out = ArrayList<String>()
        var pendingAdj = ArrayList<String>()
        for (w in words) {
            val color = lookup(COLORS, colorsPlain, w)
            val adj = lookup(ADJ, adjPlain, w)
            val prep = PREP[w]
            val noun = lookup(NOUNS, nounsPlain, w)
            when {
                prep != null -> { out += pendingAdj; pendingAdj = ArrayList(); out += prep }
                noun != null -> { out += pendingAdj; pendingAdj = ArrayList(); out += noun }
                color != null || adj != null -> {
                    // En français l'adjectif suit souvent le nom : on le remet devant
                    val a = color ?: adj!!
                    if (out.isNotEmpty() && out.last() !in PREP.values) out.add(out.lastIndex, a) else pendingAdj += a
                }
                else -> { out += pendingAdj; pendingAdj = ArrayList(); out += w }
            }
        }
        out += pendingAdj
        val all = (phrases + out).joinToString(" ").trim()
        return if (all.isEmpty()) query else "a photo of $all"
    }
}
