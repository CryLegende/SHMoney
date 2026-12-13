package org.Cry_Legende.sHMoney;

import org.Cry_Legende.sHSkins.api.SHSkinsAPI;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.UUID;

/** Seule classe qui touche à l'API de SHSkins : sans lui elle n'est jamais chargée. */
final class LienSkins {

    private LienSkins() {
    }

    /** Pose sur la tête le skin que SHSkins connaît pour ce joueur ; sans skin connu, elle garde le skin par défaut. */
    static void appliquer(SkullMeta meta, UUID joueur, String nom) {
        SHSkinsAPI.applyHead(meta, joueur, nom);
    }
}
