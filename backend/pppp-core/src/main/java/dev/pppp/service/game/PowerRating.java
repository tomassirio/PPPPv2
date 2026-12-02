package dev.pppp.service.game;

import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Power Rating per species, Gen 2 dex number 1..251, from its base stat total (BST: the six base stats added up, the
 * number competitive play ranks species by). The totals are BaseData's in the Crystal ROM (pret
 * data/pokemon/base_stats, the same in Gold and Silver). Bands: S+ box legends (Mewtwo, Lugia, Ho-Oh) and M mythicals
 * (Mew, Celebi) 100, S the legendary birds and beasts 85, A 525+ 70, B 480-524 45, C 420-479 30, D 340-419 20, E 300-339 10, F under 300 5. A few whose
 * total undersells them in Gen 2 play are moved up by hand ({@link #RAISED}).
 */
public final class PowerRating {
    private PowerRating() {}

    /** BST by dex number - 1. */
    private static final int[] BST = {
            318, 405, 525, 309, 405, 534, 314, 405, 530, 195, 205, 385, 195, 205, 385, 251, 349, 469, 253, 413,
            262, 442, 288, 438, 300, 475, 300, 450, 275, 365, 495, 273, 365, 495, 323, 473, 299, 505, 270, 425,
            245, 455, 320, 395, 480, 285, 405, 305, 450, 265, 405, 290, 440, 320, 500, 305, 455, 350, 555, 300,
            385, 500, 310, 400, 490, 305, 405, 505, 300, 390, 480, 335, 515, 300, 390, 485, 410, 500, 315, 490,
            325, 465, 352, 310, 460, 325, 475, 325, 500, 305, 525, 310, 405, 500, 385, 328, 483, 325, 475, 330,
            480, 325, 520, 320, 425, 455, 455, 385, 340, 490, 345, 485, 450, 435, 490, 295, 440, 320, 450, 340,
            520, 460, 500, 455, 490, 495, 500, 490, 200, 540, 535, 288, 325, 525, 525, 525, 395, 355, 495, 355,
            495, 515, 540, 580, 580, 580, 300, 420, 600, 680, 600, 318, 405, 525, 309, 405, 534, 314, 405, 530,
            215, 415, 262, 442, 265, 390, 250, 390, 535, 330, 460, 205, 218, 210, 245, 405, 320, 470, 280, 365,
            500, 480, 250, 410, 410, 500, 250, 340, 450, 360, 180, 425, 390, 210, 430, 525, 525, 405, 490, 435,
            336, 405, 455, 290, 465, 415, 430, 510, 300, 450, 430, 500, 505, 500, 430, 330, 500, 250, 410, 250,
            450, 380, 300, 480, 330, 465, 465, 330, 500, 540, 330, 500, 515, 465, 250, 210, 455, 305, 360, 365,
            490, 540, 580, 580, 580, 300, 410, 600, 680, 680, 600
    };

    /** Hand picks over the BST band: Steelix (200 Def), Scizor and Heracross (Gen 2's best attackers), Skarmory. */
    static final Map<Integer, String> RAISED = Map.of(208, "A", 212, "A", 214, "A", 227, "B");

    private static final Map<String, Integer> POINTS = Map.of("S+", 100, "S", 85, "M", 100, "A", 70, "B", 45, "C", 30, "D", 20,
            "E", 10, "F", 5);

    /** Articuno, Zapdos, Moltres, Raikou, Entei, Suicune. */
    private static final Set<Integer> LEGENDS = Set.of(144, 145, 146, 243, 244, 245);

    static final int TOTAL_WITHOUT_MYTHICALS = IntStream.rangeClosed(1, 251).filter(d -> d != 151 && d != 251)
            .map(PowerRating::of).sum();

    /** The species' base stat total; 0 outside 1..251. */
    public static int bst(int dex) {
        return dex >= 1 && dex <= 251 ? BST[dex - 1] : 0;
    }

    /** The species' tier letter (S+, S, M, A..F, see the class comment); null outside 1..251. */
    public static String tier(int dex) {
        if (dex < 1 || dex > 251) return null;
        if (dex == 151 || dex == 251) return "M";
        if (dex == 150 || dex == 249 || dex == 250) return "S+";
        if (LEGENDS.contains(dex)) return "S";
        String raised = RAISED.get(dex);
        if (raised != null) return raised;
        int t = bst(dex);
        return t >= 525 ? "A" : t >= 480 ? "B" : t >= 420 ? "C" : t >= 340 ? "D" : t >= 300 ? "E" : "F";
    }

    /** The species' PR (its tier's points); 0 outside 1..251. */
    static int of(int dex) {
        String t = tier(dex);
        return t == null ? 0 : POINTS.get(t);
    }
}
