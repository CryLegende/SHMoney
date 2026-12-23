package org.Cry_Legende.sHMoney;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * L'argent reçu par /pay pendant l'absence d'un joueur, lu à sa connexion et gardé jusqu'à son départ. Il n'est retiré de
 * la base qu'une fois montré (message du chat, ou première lecture de %shmoney_absence%) : un joueur reparti avant de le
 * voir le retrouve à sa connexion suivante.
 *
 * @param parJoueur le total de chaque joueur qui a envoyé, dans l'ordre des premiers envois
 * @param dernierId la dernière ligne lue en base
 * @param montre    vrai une fois montré
 */
record EnvoisRecus(Map<String, Double> parJoueur, long dernierId, AtomicBoolean montre) {

    static EnvoisRecus de(List<Base.Recu> recus) {
        Map<String, Double> parJoueur = new LinkedHashMap<>();
        long dernier = 0;
        for (Base.Recu r : recus) {
            parJoueur.merge(r.de(), r.montant(), Double::sum);
            dernier = Math.max(dernier, r.id());
        }
        return new EnvoisRecus(parJoueur, dernier, new AtomicBoolean());
    }

    /** La ligne courte de %shmoney_absence% : le total et de qui il vient. */
    String ligne(Textes t) {
        double total = parJoueur.values().stream().mapToDouble(Double::doubleValue).sum();
        return t.texte(parJoueur.size() == 1 ? "envoi.absence.court-un" : "envoi.absence.court",
                "montant", Montants.nombre(total), "nombre", String.valueOf(parJoueur.size()), "joueur", parJoueur.keySet().iterator().next());
    }
}
