package org.Cry_Legende.sHMoney;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.entity.Player;

/** Seule classe qui touche à PlaceholderAPI : jamais chargée sans lui. */
final class LienPapi {

    private LienPapi() {
    }

    static String remplir(Player p, String texte) {
        return PlaceholderAPI.setPlaceholders(p, texte);
    }
}
