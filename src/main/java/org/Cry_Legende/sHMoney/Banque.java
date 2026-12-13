package org.Cry_Legende.sHMoney;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;
import java.util.logging.Level;

/**
 * Le journal des banques d'île, à part de celui du porte-monnaie mais sur le même fil (« SHMoney-journal »). Un dépôt ou
 * un retrait réussi (n'importe quel fil) entre dans une file ; le fil du journal la vide chaque seconde, réunit les
 * mouvements en lignes ({@link RegroupementBanque}) et les écrit en base toutes les quelques secondes. Ce que chaque
 * banque a reçu aujourd'hui est gardé en mémoire, lisible depuis n'importe quel fil (placeholders).
 * <p>
 * Le journal ne fait que lire : un mouvement perdu ici ne change jamais l'argent d'une banque.
 */
final class Banque {

    /** Repère posé la première fois que l'écoute des banques démarre : l'ancien historique est repris jusque-là. */
    static final String REPERE_DEBUT = "banque-debut";
    /** Repère posé quand l'ancien historique a été repris. */
    static final String REPERE_REPRISE = "banque-reprise";

    /** Ce qu'un menu montre : une page de lignes (plus récentes d'abord), s'il y en a d'autres, le bilan par source. */
    record Vue(List<RegroupementBanque.Lue> lignes, boolean suite, Map<String, Base.Totaux> bilan, boolean horsLigne) {
    }

    /** Ce qui est entré dans chaque banque aujourd'hui, par source : écrit par le fil du journal, lu par tous. */
    static final class EntreesDuJour {
        private record Jour(LocalDate date, Map<UUID, Map<String, Double>> parIle) {
        }

        private volatile Jour jour = new Jour(LocalDate.MIN, new ConcurrentHashMap<>());

        void ajouter(UUID ile, String source, LocalDate date, double montant) {
            Jour j = jour;
            if (date.isBefore(j.date())) {
                return;
            }
            if (date.isAfter(j.date())) {
                j = new Jour(date, new ConcurrentHashMap<>());
                jour = j;
            }
            j.parIle().computeIfAbsent(ile, k -> new ConcurrentHashMap<>()).merge(source, montant, Double::sum);
        }

        void remplacer(LocalDate date, Map<UUID, Map<String, Double>> valeurs) {
            Map<UUID, Map<String, Double>> m = new ConcurrentHashMap<>();
            for (Map.Entry<UUID, Map<String, Double>> e : valeurs.entrySet()) {
                m.put(e.getKey(), new ConcurrentHashMap<>(e.getValue()));
            }
            jour = new Jour(date, m);
        }

        /** Ce que la banque de cette île a reçu aujourd'hui de cette source (null = toutes). */
        double lire(UUID ile, String source, LocalDate aujourdhui) {
            Jour j = jour;
            if (ile == null || !j.date().equals(aujourdhui)) {
                return 0;
            }
            Map<String, Double> m = j.parIle().get(ile);
            if (m == null) {
                return 0;
            }
            if (source != null) {
                return m.getOrDefault(source, 0.0);
            }
            double t = 0;
            for (double v : m.values()) {
                t += v;
            }
            return t;
        }
    }

    private final SHMoney plugin;
    private final ScheduledExecutorService fil;
    private final ConcurrentLinkedQueue<RegroupementBanque.Mouvement> entrants = new ConcurrentLinkedQueue<>();
    private final EntreesDuJour entreesDuJour = new EntreesDuJour();
    private final LongAdder recus = new LongAdder();
    private final LongAdder nanos = new LongAdder();
    private final Set<String> sansRegle = ConcurrentHashMap.newKeySet();
    private volatile Base base;
    private volatile String reprise = "en attente";
    private volatile boolean branchee;
    // seulement sur le fil du journal
    private final RegroupementBanque regroupement;
    private long derniereAlerte;
    private long recusAvant;
    /** Début de l'écoute et repère posé en base : lus et écrits sur le fil du journal (debutEcoute aussi avant). */
    private volatile long debutEcoute;
    private boolean debutEnBase;
    private long nanosAvant;

    Banque(SHMoney plugin, Base base, ScheduledExecutorService fil) {
        this.plugin = plugin;
        this.base = base;
        this.fil = fil;
        Reglages r = plugin.reglages();
        this.regroupement = new RegroupementBanque(r.banqueFusionMs, r.fuseau, r.banqueParJoueur);
    }

    void demarrer() {
        int ecriture = Math.max(2, plugin.reglages().ecritureSecondes);
        fil.execute(() -> garder(this::reconstruire));
        fil.scheduleWithFixedDelay(() -> garder(this::trier), 1, 1, TimeUnit.SECONDS);
        fil.scheduleWithFixedDelay(() -> garder(() -> ecrire(false)), ecriture, ecriture, TimeUnit.SECONDS);
        fil.scheduleWithFixedDelay(() -> garder(this::purger), 3, 360, TimeUnit.MINUTES);
    }

    private void garder(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Banque : " + e, e);
        }
    }

    /** Un dépôt ou un retrait réussi, depuis n'importe quel fil. */
    void noter(RegroupementBanque.Mouvement m, long dureeNanos) {
        entrants.offer(m);
        recus.increment();
        nanos.add(dureeNanos);
    }

    void sansRegle(String nom) {
        sansRegle.add(nom);
    }

    void branchee(boolean b) {
        branchee = b;
    }

    /** Ce que la banque de cette île a reçu aujourd'hui (source null = toutes), sans attendre : pour les placeholders. */
    double entreesDuJour(UUID ile, String source) {
        return entreesDuJour.lire(ile, source, LocalDate.now(plugin.reglages().fuseau));
    }

    private void trier() {
        Reglages r = plugin.reglages();
        regroupement.regler(r.banqueFusionMs, r.fuseau, r.banqueParJoueur);
        RegroupementBanque.Mouvement m;
        while ((m = entrants.poll()) != null) {
            regroupement.ajouter(m);
            if (m.entree()) {
                entreesDuJour.ajouter(m.ile(), m.source(), regroupement.jour(m.quand()), m.montant());
            }
        }
        regroupement.fermer(System.currentTimeMillis());
    }

    private void ecrire(boolean tout) {
        trier();
        if (tout) {
            regroupement.toutFermer();
        }
        if (regroupement.vide()) {
            return;
        }
        if (!debutPose()) {
            // sans le repère de début, la reprise suivante pourrait relire ces mouvements dans SSB2 : rien n'est écrit
            return;
        }
        List<RegroupementBanque.Ligne> a = new ArrayList<>(regroupement.aInserer());
        a.addAll(regroupement.morceaux());
        try {
            base.ecrireBanque(a, null, 0);
            regroupement.ecrit();
        } catch (SQLException e) {
            long maintenant = System.currentTimeMillis();
            if (maintenant - derniereAlerte > 60_000) {
                derniereAlerte = maintenant;
                plugin.getLogger().warning("Banque : historique non écrit, nouvel essai dans quelques secondes (" + a.size()
                        + " ligne(s) en attente) : " + e.getMessage());
            }
            regroupement.limiter(100_000);
        }
    }

    private void purger() {
        Reglages r = plugin.reglages();
        try {
            int n = base.purgerBanque(System.currentTimeMillis() - r.banqueGarderJours * 86_400_000L);
            if (n > 0) {
                plugin.getLogger().info("Banque : " + n + " ligne(s) trop ancienne(s) effacée(s).");
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Banque : nettoyage impossible (" + e.getMessage() + ").");
        }
    }

    /** Ce que chaque banque a reçu aujourd'hui, relu en base (et dans ce qui n'y est pas encore). */
    private void reconstruire() {
        Reglages r = plugin.reglages();
        LocalDate aujourdhui = LocalDate.now(r.fuseau);
        long debutDuJour = aujourdhui.atStartOfDay(r.fuseau).toInstant().toEpochMilli();
        trier();
        Map<UUID, Map<String, Double>> m;
        try {
            m = base.entreesBanque(debutDuJour);
        } catch (SQLException e) {
            plugin.getLogger().warning("Banque : sommes du jour illisibles (" + e.getMessage() + ").");
            return;
        }
        for (RegroupementBanque.Ligne l : regroupement.toutEnMemoire()) {
            if (l.entree && l.fin >= debutDuJour) {
                m.computeIfAbsent(l.ile, k -> new HashMap<>()).merge(l.source, l.montant, Double::sum);
            }
        }
        entreesDuJour.remplacer(aujourdhui, m);
    }

    /**
     * Une page de l'historique d'une île (à partir de « debut », « nombre » lignes, filtre 0 tout / 1 par joueur /
     * 2 automatiques) et son bilan sur 30 jours. Sans base, seulement ce qui est en mémoire.
     */
    CompletableFuture<Vue> vue(UUID ile, int filtre, int debut, int nombre) {
        return CompletableFuture.supplyAsync(() -> {
            Reglages r = plugin.reglages();
            trier();
            LocalDate aujourdhui = LocalDate.now(r.fuseau);
            long maintenant = System.currentTimeMillis();
            List<RegroupementBanque.Lue> memoire = regroupement.enMemoire(ile, filtre);
            List<RegroupementBanque.Lue> lues = List.of();
            List<RegroupementBanque.Lue> montants = List.of();
            boolean horsLigne = false;
            try {
                lues = base.lignesBanque(ile, filtre, debut + nombre + 1 + memoire.size(), maintenant - r.banqueGarderJours * 86_400_000L);
                montants = base.montantsBanque(ile, aujourdhui.minusDays(29).atStartOfDay(r.fuseau).toInstant().toEpochMilli());
            } catch (SQLException e) {
                horsLigne = true;
            }
            List<RegroupementBanque.Lue> toutes = RegroupementBanque.reunir(lues, memoire);
            int fin = Math.min(toutes.size(), debut + nombre);
            List<RegroupementBanque.Lue> page = debut < fin ? new ArrayList<>(toutes.subList(debut, fin)) : List.of();
            Map<String, Base.Totaux> bilan = new HashMap<>();
            List<RegroupementBanque.Lue> pourBilan = new ArrayList<>(montants);
            pourBilan.addAll(filtre == 0 ? memoire : regroupement.enMemoire(ile, 0));
            for (RegroupementBanque.Lue l : pourBilan) {
                LocalDate jour = regroupement.jour(l.fin());
                if (aujourdhui.toEpochDay() - jour.toEpochDay() > 29) {
                    continue;
                }
                bilan.computeIfAbsent(l.source(), k -> new Base.Totaux())
                        .ajouter(Base.periode(aujourdhui, jour), l.entree() ? l.montant() : 0, l.entree() ? 0 : l.montant());
            }
            return new Vue(page, toutes.size() > debut + nombre, bilan, horsLigne);
        }, fil);
    }

    /**
     * Retient le début de l'écoute (à appeler avant de brancher l'écouteur) : posé en base sur le fil du journal avant
     * toute écriture d'un mouvement, pour que la reprise de l'ancien historique ne relise jamais ce qui a été écrit en
     * direct. Base injoignable : réessayé avant chaque écriture, qui attend.
     */
    void debutEcoute(long debut) {
        this.debutEcoute = debut;
        fil.execute(() -> garder(this::debutPose));
    }

    /** Sur le fil du journal : vrai une fois le repère de début en base. */
    private boolean debutPose() {
        if (debutEnBase) {
            return true;
        }
        if (debutEcoute <= 0) {
            return false;
        }
        try {
            base.poserRepereSiAbsent(REPERE_DEBUT, debutEcoute);
            debutEnBase = true;
        } catch (SQLException e) {
            long maintenant = System.currentTimeMillis();
            if (maintenant - derniereAlerte > 60_000) {
                derniereAlerte = maintenant;
                plugin.getLogger().warning("Banque : repère de début non écrit, l'historique attend (" + e.getMessage() + ").");
            }
        }
        return debutEnBase;
    }

    /**
     * Pose le repère de début d'écoute (une seule fois : la première valeur reste), puis reprend l'ancien historique s'il
     * ne l'a pas encore été. « lecture » lit, pour un début et une date la plus ancienne, les transactions réussies des
     * banques faites avant ce début ; elle tourne sur le fil du journal.
     */
    void reprendre(long debutEcoute, BiFunction<Long, Long, List<RegroupementBanque.Mouvement>> lecture) {
        fil.execute(() -> garder(() -> {
            try {
                long debut = base.poserRepereSiAbsent(REPERE_DEBUT, debutEcoute);
                Long fait = base.repere(REPERE_REPRISE);
                if (fait != null) {
                    reprise = "repris";
                    return;
                }
                Reglages r = plugin.reglages();
                long t0 = System.nanoTime();
                List<RegroupementBanque.Mouvement> anciens = lecture.apply(debut, System.currentTimeMillis() - r.banqueGarderJours * 86_400_000L);
                long lu = System.nanoTime();
                Set<UUID> iles = new java.util.HashSet<>();
                for (RegroupementBanque.Mouvement m : anciens) {
                    iles.add(m.ile());
                }
                List<RegroupementBanque.Ligne> a = regrouper(anciens, new RegroupementBanque(r.banqueFusionMs, r.fuseau, r.banqueParJoueur));
                base.ecrireBanque(a, REPERE_REPRISE, System.currentTimeMillis());
                long ecrit = System.nanoTime();
                reprise = "repris";
                plugin.getLogger().info("Banque : ancien historique repris, " + anciens.size() + " transactions de " + iles.size()
                        + " îles en " + a.size() + " lignes (lecture " + (lu - t0) / 1_000_000 + " ms, regroupement et écriture "
                        + (ecrit - lu) / 1_000_000 + " ms, hors du fil principal).");
                reconstruire();
            } catch (SQLException e) {
                reprise = "en échec";
                plugin.getLogger().warning("Banque : ancien historique non repris, nouvel essai au prochain démarrage ("
                        + e.getMessage() + ").");
            }
        }));
    }

    /** Les lignes de l'ancien historique : mouvements remis dans l'ordre, réunis avec les mêmes règles qu'en direct. */
    static List<RegroupementBanque.Ligne> regrouper(List<RegroupementBanque.Mouvement> anciens, RegroupementBanque g) {
        List<RegroupementBanque.Mouvement> tries = new ArrayList<>(anciens);
        tries.sort((a, b) -> Long.compare(a.quand(), b.quand()));
        for (RegroupementBanque.Mouvement m : tries) {
            g.ajouter(m);
        }
        g.toutFermer();
        List<RegroupementBanque.Ligne> a = new ArrayList<>(g.aInserer());
        a.addAll(g.morceaux());
        return a;
    }

    /**
     * Une transaction réussie de l'ancien historique : joueur connu = dépôt ou retrait d'un membre ; sans joueur, un dépôt
     * vient des ventes automatiques des coffres (seuls à verser à la banque sans joueur jusqu'ici), un retrait d'une
     * commande.
     */
    static RegroupementBanque.Mouvement ancien(Sources sources, UUID ile, UUID joueur, boolean entree, long quand, double montant) {
        String source = joueur != null ? sources.banqueMembre : entree ? sources.banqueAncien : sources.banqueCommande;
        return new RegroupementBanque.Mouvement(ile, quand, source, joueur, entree, montant);
    }

    /**
     * Pour /shmoney statut : mouvements reçus, coût moyen en µs depuis le démarrage et depuis le statut précédent, plugins
     * sans règle, écoute branchée, reprise.
     */
    synchronized String[] etat() {
        long n = recus.sum();
        long ns = nanos.sum();
        double us = n == 0 ? 0 : ns / 1000.0 / n;
        long dn = n - recusAvant;
        double dus = dn == 0 ? 0 : (ns - nanosAvant) / 1000.0 / dn;
        recusAvant = n;
        nanosAvant = ns;
        return new String[]{String.valueOf(n), String.format(java.util.Locale.ROOT, "%.1f", us), String.valueOf(dn),
                String.format(java.util.Locale.ROOT, "%.1f", dus), sansRegle.isEmpty() ? "-" : String.join(", ", sansRegle),
                String.valueOf(branchee), reprise};
    }

    /** Arrêt : tout ce qui est en mémoire est écrit (10 s au plus). Le fil, lui, est arrêté par le journal. */
    void arreter() {
        try {
            fil.submit(() -> garder(() -> ecrire(true))).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().warning("Banque : écriture finale incomplète (" + e + ").");
        }
    }
}
