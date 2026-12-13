package org.Cry_Legende.sHMoney;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Les mouvements d'une banque d'île réunis en lignes. Deux façons :
 * <ul>
 *     <li>les sources « par joueur » (membre, casino, staff) : une ligne par joueur, source et sens, qui grossit tant
 *     qu'elle a bougé il y a moins de « fusion » et reste dans le même jour ;</li>
 *     <li>toutes les autres (ventes automatiques) : une seule ligne par île, source, sens et jour, sans joueur. Elle est
 *     écrite en base par morceaux (ce qui s'est ajouté depuis la dernière écriture), réunis par sa clé « groupe ».</li>
 * </ul>
 * Pas de verrou : un seul fil s'en sert (celui du journal, ou celui de la reprise de l'ancien historique).
 */
final class RegroupementBanque {

    /** Un dépôt ou un retrait réussi. Montant toujours positif ; joueur null pour une source sans joueur. */
    record Mouvement(UUID ile, long quand, String source, UUID joueur, boolean entree, double montant) {
    }

    /** Une ligne de l'historique. groupe = clé de la ligne du jour d'une source automatique, null sinon. */
    static final class Ligne {
        final UUID ile;
        final String source;
        final UUID joueur;
        final boolean entree;
        final String groupe;
        final LocalDate jour;
        long debut;
        long fin;
        double montant;
        int nombre;

        Ligne(UUID ile, String source, UUID joueur, boolean entree, String groupe, LocalDate jour, long quand) {
            this.ile = ile;
            this.source = source;
            this.joueur = joueur;
            this.entree = entree;
            this.groupe = groupe;
            this.jour = jour;
            this.debut = quand;
            this.fin = quand;
        }

        void ajouter(long quand, double m, int n) {
            debut = Math.min(debut, quand);
            fin = Math.max(fin, quand);
            montant += m;
            nombre += n;
        }

        Lue lue() {
            return new Lue(debut, fin, source, joueur, entree, montant, nombre, groupe);
        }
    }

    /** Une ligne telle que les menus la lisent (base ou mémoire). */
    record Lue(long debut, long fin, String source, UUID joueur, boolean entree, double montant, int nombre, String groupe) {
        boolean auto() {
            return groupe != null;
        }

        Lue plus(Lue autre) {
            return new Lue(Math.min(debut, autre.debut), Math.max(fin, autre.fin), source, joueur, entree,
                    montant + autre.montant, nombre + autre.nombre, groupe);
        }
    }

    private record CleJoueur(UUID ile, String source, UUID joueur, boolean entree) {
    }

    private long fusionMs;
    private ZoneId fuseau;
    private Set<String> parJoueur;
    private final Map<CleJoueur, Ligne> ouvertes = new HashMap<>();
    private final List<Ligne> aInserer = new ArrayList<>();
    private final Map<String, Ligne> morceaux = new LinkedHashMap<>();

    RegroupementBanque(long fusionMs, ZoneId fuseau, Set<String> parJoueur) {
        this.fusionMs = fusionMs;
        this.fuseau = fuseau;
        this.parJoueur = parJoueur;
    }

    /** Nouveaux réglages (rechargement) : valent pour les mouvements suivants. */
    void regler(long fusionMs, ZoneId fuseau, Set<String> parJoueur) {
        this.fusionMs = fusionMs;
        this.fuseau = fuseau;
        this.parJoueur = parJoueur;
    }

    LocalDate jour(long quand) {
        return Instant.ofEpochMilli(quand).atZone(fuseau).toLocalDate();
    }

    boolean parJoueur(String source) {
        return parJoueur.contains(source);
    }

    /** Clé de la ligne du jour d'une source automatique. */
    static String groupe(UUID ile, String source, boolean entree, LocalDate jour) {
        return ile + "|" + source + "|" + (entree ? "+" : "-") + "|" + jour;
    }

    void ajouter(Mouvement m) {
        if (m.montant() <= 0) {
            return;
        }
        LocalDate jour = jour(m.quand());
        if (parJoueur(m.source())) {
            CleJoueur k = new CleJoueur(m.ile(), m.source(), m.joueur(), m.entree());
            Ligne l = ouvertes.get(k);
            if (l != null && (m.quand() - l.fin > fusionMs || !l.jour.equals(jour))) {
                aInserer.add(l);
                ouvertes.remove(k);
                l = null;
            }
            if (l == null) {
                l = new Ligne(m.ile(), m.source(), m.joueur(), m.entree(), null, jour, m.quand());
                ouvertes.put(k, l);
            }
            l.ajouter(m.quand(), m.montant(), 1);
        } else {
            String g = groupe(m.ile(), m.source(), m.entree(), jour);
            morceaux.computeIfAbsent(g, x -> new Ligne(m.ile(), m.source(), null, m.entree(), g, jour, m.quand()))
                    .ajouter(m.quand(), m.montant(), 1);
        }
    }

    /** Ferme les lignes par joueur qui n'ont pas bougé depuis « fusion » ou qui sont d'un autre jour. */
    void fermer(long maintenant) {
        LocalDate aujourdhui = jour(maintenant);
        for (Iterator<Ligne> it = ouvertes.values().iterator(); it.hasNext(); ) {
            Ligne l = it.next();
            if (maintenant - l.fin > fusionMs || !l.jour.equals(aujourdhui)) {
                aInserer.add(l);
                it.remove();
            }
        }
    }

    /** Ferme toutes les lignes ouvertes (arrêt, fin de la reprise). */
    void toutFermer() {
        aInserer.addAll(ouvertes.values());
        ouvertes.clear();
    }

    /** Lignes par joueur fermées, à insérer. */
    List<Ligne> aInserer() {
        return aInserer;
    }

    /** Morceaux des lignes du jour (ce qui s'est ajouté depuis la dernière écriture), à ajouter à leur ligne en base. */
    Collection<Ligne> morceaux() {
        return morceaux.values();
    }

    boolean vide() {
        return aInserer.isEmpty() && morceaux.isEmpty();
    }

    /** Ce qui a été écrit en base est oublié. */
    void ecrit() {
        aInserer.clear();
        morceaux.clear();
    }

    /** Base perdue longtemps : les plus vieilles lignes à insérer sont abandonnées plutôt que de remplir la mémoire. */
    void limiter(int max) {
        int trop = aInserer.size() - max;
        if (trop > 0) {
            aInserer.subList(0, trop).clear();
        }
    }

    /**
     * Ce qui n'est pas encore en base pour cette île : lignes par joueur (ouvertes et fermées) et morceaux des lignes du
     * jour. filtre 0 = tout, 1 = par joueur, 2 = automatiques.
     */
    List<Lue> enMemoire(UUID ile, int filtre) {
        List<Lue> out = new ArrayList<>();
        if (filtre != 2) {
            for (Ligne l : ouvertes.values()) {
                if (l.ile.equals(ile)) {
                    out.add(l.lue());
                }
            }
            for (Ligne l : aInserer) {
                if (l.ile.equals(ile)) {
                    out.add(l.lue());
                }
            }
        }
        if (filtre != 1) {
            for (Ligne l : morceaux.values()) {
                if (l.ile.equals(ile)) {
                    out.add(l.lue());
                }
            }
        }
        return out;
    }

    /**
     * Réunit des lignes lues en base et celles de la mémoire : le morceau d'une ligne du jour s'ajoute à sa ligne en base
     * (même groupe), le reste s'ajoute à la liste. Plus récentes d'abord.
     */
    static List<Lue> reunir(List<Lue> base, List<Lue> memoire) {
        Map<String, Integer> parGroupe = new HashMap<>();
        List<Lue> out = new ArrayList<>(base.size() + memoire.size());
        for (Lue l : base) {
            if (l.groupe() != null) {
                parGroupe.put(l.groupe(), out.size());
            }
            out.add(l);
        }
        for (Lue l : memoire) {
            Integer i = l.groupe() == null ? null : parGroupe.get(l.groupe());
            if (i != null) {
                out.set(i, out.get(i).plus(l));
            } else {
                if (l.groupe() != null) {
                    parGroupe.put(l.groupe(), out.size());
                }
                out.add(l);
            }
        }
        out.sort((a, b) -> Long.compare(b.fin(), a.fin()));
        return out;
    }

    /** Tout ce qui n'est pas encore en base, toutes îles confondues. */
    List<Ligne> toutEnMemoire() {
        List<Ligne> out = new ArrayList<>(ouvertes.values());
        out.addAll(aInserer);
        out.addAll(morceaux.values());
        return out;
    }

    /** Lignes par joueur encore ouvertes. */
    int ouvertes() {
        return ouvertes.size();
    }
}
