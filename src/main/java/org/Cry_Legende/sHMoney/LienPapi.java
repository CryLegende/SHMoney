package org.Cry_Legende.sHMoney;

import org.Cry_Legende.socle.Variables;
import org.bukkit.entity.Player;

/** Seule classe (avec ExpansionPapi) qui touche à PlaceholderAPI : jamais chargée sans lui. */
final class LienPapi {

    private static ExpansionPapi expansion;

    private LienPapi() {
    }

    static String remplir(Player p, String texte) {
        return Variables.remplacer(p, texte);
    }

    /** Déclare les placeholders %shmoney_...% (une fois). */
    static synchronized void enregistrer(SHMoney plugin) {
        if (expansion == null || !expansion.isRegistered()) {
            expansion = new ExpansionPapi(plugin);
            expansion.register();
        }
    }

    static synchronized void retirer() {
        if (expansion != null) {
            expansion.unregister();
            expansion = null;
        }
    }
}
