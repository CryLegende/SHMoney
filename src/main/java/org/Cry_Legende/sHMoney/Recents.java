package org.Cry_Legende.sHMoney;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.UUID;

/**
 * Les mouvements des dernières secondes causés par un plugin qui donne le détail de ses ventes, pour rendre chaque objet
 * annoncé juste après le paiement à la ligne qui l'a payé. Seulement sur le fil du journal.
 */
final class Recents {

    /** Temps laissé au plugin entre le paiement et son annonce (l'hôtel des ventes écrit en base entre les deux). */
    static final long DUREE_MS = 10_000;

    private record Recent(UUID joueur, String plugin, boolean entree, long quand, Journal.Ligne ligne) {
    }

    private final ArrayDeque<Recent> file = new ArrayDeque<>();

    void noter(Journal.Mouvement m, Journal.Ligne ligne) {
        file.addLast(new Recent(m.joueur, m.plugin, m.montant > 0, m.quand, ligne));
    }

    /**
     * Ajoute l'objet à la ligne du mouvement le plus récent du même joueur, du même plugin et du même sens, si ce qui n'y est
     * pas encore détaillé suffit à le payer. Faux s'il n'y en a pas : le détail est alors perdu, jamais mis ailleurs.
     */
    boolean placer(Journal.Vendu v) {
        for (Iterator<Recent> it = file.descendingIterator(); it.hasNext(); ) {
            Recent r = it.next();
            if (v.quand() - r.quand() > DUREE_MS) {
                return false;
            }
            Journal.Ligne l = r.ligne();
            if (l.ecrite || r.entree() != v.entree() || !r.joueur().equals(v.joueur()) || !r.plugin().equalsIgnoreCase(v.plugin())) {
                continue;
            }
            double paye = Math.abs(l.montant);
            double note = l.objets == null ? 0 : l.objets.montant();
            // les prix d'une même vente sont arrondis un par un : l'écart avec la somme payée reste sous un millième
            if (paye - note + Math.max(0.05, paye * 0.001) < v.montant()) {
                continue;
            }
            if (l.objets == null) {
                l.objets = new Objets();
            }
            l.objets.ajouter(v.matiere(), v.nom(), v.quantite(), v.montant());
            return true;
        }
        return false;
    }

    /** Oublie les mouvements trop anciens pour recevoir encore un détail. */
    void oublier(long maintenant) {
        while (!file.isEmpty() && maintenant - file.peekFirst().quand() > DUREE_MS) {
            file.pollFirst();
        }
    }
}
