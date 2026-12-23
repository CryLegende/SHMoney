package org.Cry_Legende.sHMoney;

import org.Cry_Legende.sHIgnore.SHIgnoreAPI;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Seule classe qui touche à l'API de SHIgnore : sans lui elle n'est jamais chargée. */
final class LienIgnore {

    /** Permission de SHIgnore : les messages et demandes de ce joueur passent toujours. */
    private static final String PASSE = "shignore.bypass";

    private LienIgnore() {
    }

    /** Vrai si « lecteur » ne doit rien recevoir de « auteur ». */
    static boolean ignore(UUID lecteur, Player auteur) {
        return SHIgnoreAPI.ignore(lecteur, auteur.getUniqueId()) && !auteur.hasPermission(PASSE);
    }

    /** Vrai si « auteur » a mis « cible » dans sa propre liste. */
    static boolean aIgnore(Player auteur, UUID cible) {
        return SHIgnoreAPI.ignore(auteur.getUniqueId(), cible) && !auteur.hasPermission(PASSE);
    }
}
