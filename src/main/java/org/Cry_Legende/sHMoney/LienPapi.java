package org.Cry_Legende.sHMoney;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.entity.Player;

/** Seule classe (avec ExpansionPapi) qui touche à PlaceholderAPI : jamais chargée sans lui. */
final class LienPapi {

    private static ExpansionPapi expansion;

    private LienPapi() {
    }

    static String remplir(Player p, String texte) {
        return PlaceholderAPI.setPlaceholders(p, texte);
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
