package org.Cry_Legende.sHMoney;

import org.Cry_Legende.sHCoffres.SHCoffresAPI;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Seule classe qui touche à SHCoffres : jamais chargée sans lui, ni avec une version sans résumé ni récolte. */
final class LienCoffres {

    private LienCoffres() {
    }

    /** Vrai si SHCoffres donne le résumé et la récolte des coffres d'un joueur. */
    static boolean disponible() {
        try {
            SHCoffresAPI.class.getMethod("resume", UUID.class);
            SHCoffresAPI.class.getMethod("recolter", Player.class);
            return true;
        } catch (NoSuchMethodException | LinkageError e) {
            return false;
        }
    }

    /** {coffres, en vente, argent en attente}. */
    static double[] resume(UUID joueur) {
        SHCoffresAPI.Resume r = SHCoffresAPI.resume(joueur);
        return new double[]{r.coffres(), r.enVente(), r.enAttente()};
    }

    static double recolter(Player joueur) {
        return SHCoffresAPI.recolter(joueur);
    }
}
