package org.Cry_Legende.sHMoney;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Les demandes d'argent en cours : une seule à la fois d'un joueur vers un autre, avec les délais entre deux demandes. Une
 * demande refusée en silence disparaît pour celui qui l'a reçue et reste en cours pour celui qui l'a faite, jusqu'à son
 * terme : rien ne lui dit la différence. Les heures sont données par l'appelant (millisecondes).
 */
final class Demandes {

    /** Une demande de « de » à « a ». */
    record Demande(UUID de, String nomDe, UUID a, String nomA, BigDecimal montant, String mot, long fin) {

        /** Ce montant, écrit dans le bouton d'un message, est le sien : le bouton d'une demande passée ne paie pas la suivante. */
        boolean porte(String montantEcrit) {
            return Montants.brut(montant).equals(montantEcrit);
        }
    }

    enum Refus {
        /** Une demande à ce joueur est encore en cours. */
        DEJA,
        /** Trop tôt après la demande précédente, à n'importe qui. */
        ATTENTE,
        /** Trop tôt après une demande au même joueur refusée ou restée sans réponse. */
        REPOS,
        /** Le joueur visé a déjà trop de demandes en cours. */
        TROP_RECUES
    }

    /** Refus null : la demande est en cours. « resteMs » : ce qu'il reste à attendre (ATTENTE et REPOS). */
    record Reponse(Refus refus, long resteMs) {
    }

    private record Paire(UUID de, UUID a) {
    }

    private final Map<Paire, Demande> enCours = new LinkedHashMap<>();
    /** Demandes en cours que celui qui les a reçues a refusées en silence. */
    private final Set<Paire> muettes = new HashSet<>();
    private final Map<UUID, Long> prochaine = new HashMap<>();
    private final Map<Paire, Long> repos = new HashMap<>();

    synchronized Reponse demander(Demande d, long maintenant, long attenteMs, int recuesMax) {
        repos.values().removeIf(fin -> fin <= maintenant);
        prochaine.values().removeIf(fin -> fin <= maintenant);
        Paire paire = new Paire(d.de(), d.a());
        if (enCours.containsKey(paire)) {
            return new Reponse(Refus.DEJA, 0);
        }
        Long fin = repos.get(paire);
        if (fin != null) {
            return new Reponse(Refus.REPOS, fin - maintenant);
        }
        fin = prochaine.get(d.de());
        if (fin != null) {
            return new Reponse(Refus.ATTENTE, fin - maintenant);
        }
        if (recues(d.a(), maintenant).size() >= recuesMax) {
            return new Reponse(Refus.TROP_RECUES, 0);
        }
        enCours.put(paire, d);
        prochaine.put(d.de(), maintenant + attenteMs);
        return new Reponse(null, 0);
    }

    /** Les demandes auxquelles ce joueur peut encore répondre, de la plus ancienne à la plus récente. */
    synchronized List<Demande> recues(UUID a, long maintenant) {
        List<Demande> l = new ArrayList<>();
        enCours.forEach((paire, d) -> {
            if (d.a().equals(a) && maintenant < d.fin() && !muettes.contains(paire)) {
                l.add(d);
            }
        });
        return l;
    }

    /** Retire une demande pour la payer. Vrai une seule fois, et seulement si elle court encore. */
    synchronized boolean prendre(Demande d, long maintenant) {
        Paire paire = new Paire(d.de(), d.a());
        if (maintenant >= d.fin() || muettes.contains(paire) || !enCours.remove(paire, d)) {
            return false;
        }
        return true;
    }

    /** Refuse une demande ; en silence, elle reste en cours pour celui qui l'a faite. Faux si elle ne court plus. */
    synchronized boolean refuser(Demande d, boolean silence, long maintenant, long reposMs) {
        Paire paire = new Paire(d.de(), d.a());
        if (maintenant >= d.fin() || muettes.contains(paire) || enCours.get(paire) != d) {
            return false;
        }
        if (silence) {
            muettes.add(paire);
        } else {
            enCours.remove(paire);
            repos.put(paire, maintenant + reposMs);
        }
        return true;
    }

    /** Le terme d'une demande : vrai si elle était encore en cours pour celui qui l'a faite (il est alors prévenu). */
    synchronized boolean terminer(Demande d, long maintenant, long reposMs) {
        Paire paire = new Paire(d.de(), d.a());
        if (enCours.get(paire) != d) {
            return false;
        }
        enCours.remove(paire);
        muettes.remove(paire);
        repos.put(paire, maintenant + reposMs);
        return true;
    }

    /** Un virement du même montant fait autrement (/pay tapé à la main) éteint la demande : elle ne se paie pas deux fois. */
    synchronized void payee(UUID payeur, UUID recu, BigDecimal montant) {
        Paire paire = new Paire(recu, payeur);
        Demande d = enCours.get(paire);
        if (d != null && d.montant().compareTo(montant) == 0) {
            enCours.remove(paire);
            muettes.remove(paire);
        }
    }

    /** Un joueur parti : ses demandes sont annulées, celles qu'il a reçues vont à leur terme. */
    synchronized void depart(UUID joueur) {
        enCours.keySet().removeIf(p -> p.de().equals(joueur));
        muettes.removeIf(p -> p.de().equals(joueur));
    }
}
