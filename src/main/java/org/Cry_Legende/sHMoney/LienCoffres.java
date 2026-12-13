package org.Cry_Legende.sHMoney;

import org.Cry_Legende.sHCoffres.SHCoffresAPI;

import java.util.UUID;

/** Seule classe qui touche à SHCoffres : jamais chargée sans lui, ni avec une version sans résumé. */
final class LienCoffres {

    private LienCoffres() {
    }

    /** Vrai si SHCoffres donne le résumé des coffres d'un joueur. */
    static boolean disponible() {
        try {
            SHCoffresAPI.class.getMethod("resume", UUID.class);
            return true;
        } catch (NoSuchMethodException | LinkageError e) {
            return false;
        }
    }

    /** {coffres, en vente automatique}. */
    static int[] resume(UUID joueur) {
        SHCoffresAPI.Resume r = SHCoffresAPI.resume(joueur);
        return new int[]{r.coffres(), r.enVente()};
    }
}
