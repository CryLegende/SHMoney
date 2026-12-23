package org.Cry_Legende.sHMoney;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.logging.Level;

/**
 * Le journal de l'argent. Un changement de solde (n'importe quel fil) entre dans une file ; un seul fil, celui du journal,
 * la vide chaque seconde, réunit les mouvements d'une même source qui se suivent de près en une ligne, compte les totaux par
 * jour et écrit le tout en base toutes les quelques secondes. Ce même fil répond aux menus : rien n'est partagé. Les objets
 * d'une vente, annoncés par le plugin juste après le paiement, passent par la même file et rejoignent la ligne payée.
 */
final class Journal {

    /** Ce qui entre dans la file, dans l'ordre des faits. */
    sealed interface Entree {
        long quand();
    }

    /** Un changement de solde. Le détail et le petit mot peuvent être complétés juste après (l'autre joueur d'un /pay). */
    static final class Mouvement implements Entree {
        final UUID joueur;
        final long quand;
        final double montant;
        final double solde;
        final String source;
        /** Plugin qui l'a causé, vide si c'est EssentialsX lui-même. */
        final String plugin;
        volatile String detail;
        volatile String mot = "";

        Mouvement(UUID joueur, long quand, double montant, double solde, String source, String plugin, String detail) {
            this.joueur = joueur;
            this.quand = quand;
            this.montant = montant;
            this.solde = solde;
            this.source = source;
            this.plugin = plugin;
            this.detail = detail == null ? "" : detail;
        }

        @Override
        public long quand() {
            return quand;
        }
    }

    /** Un objet vendu (entrée d'argent) ou acheté (sortie), annoncé par le plugin qui vient de payer ou d'encaisser. */
    record Vendu(UUID joueur, long quand, String plugin, boolean entree, String matiere, String nom, long quantite,
                 double montant) implements Entree {
    }

    /** Une ligne du journal : des mouvements de même sens, même source, même détail et même petit mot, qui se suivent. */
    static final class Ligne {
        final UUID joueur;
        final String source;
        final String detail;
        final String mot;
        final long debut;
        long fin;
        double montant;
        int nombre;
        double solde;
        /** Les objets vendus ou achetés, null si le plugin n'en a donné aucun. */
        Objets objets;
        /** Vrai une fois en base : la ligne ne change plus. */
        boolean ecrite;

        Ligne(UUID joueur, String source, String detail, String mot, long debut) {
            this.joueur = joueur;
            this.source = source;
            this.detail = detail;
            this.mot = mot;
            this.debut = debut;
            this.fin = debut;
        }

        Base.LigneLue lue() {
            return new Base.LigneLue(0, debut, fin, source, detail, mot, montant, nombre, solde, objets != null,
                    objets == null ? null : objets.liste());
        }
    }

    record CleTotal(UUID joueur, LocalDate jour, String source) {
    }

    private record CleLigne(UUID joueur, String source, String detail, String mot, boolean entree) {
    }

    /** Ce qu'un menu montre : une page de lignes (plus récentes d'abord), s'il y en a d'autres, les totaux par source. */
    record Instantane(List<Base.LigneLue> lignes, boolean suite, Map<String, Base.Totaux> totaux, boolean horsLigne) {
    }

    private final SHMoney plugin;
    private final ConcurrentLinkedQueue<Entree> entrants = new ConcurrentLinkedQueue<>();
    private final ScheduledExecutorService fil = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SHMoney-journal");
        t.setDaemon(true);
        return t;
    });
    // seulement sur le fil du journal
    private final Map<CleLigne, Ligne> ouvertes = new HashMap<>();
    private final List<Ligne> fermees = new ArrayList<>();
    private final Recents recents = new Recents();
    private Map<CleTotal, double[]> ajouts = new HashMap<>();
    private long derniereAlerte;

    private final LongAdder recus = new LongAdder();
    private final LongAdder nanos = new LongAdder();
    private final LongAdder objets = new LongAdder();
    private final LongAdder objetsPerdus = new LongAdder();
    private final Set<String> sansRegle = ConcurrentHashMap.newKeySet();
    private volatile long derniereEcriture;
    private long recusAvant;
    private long nanosAvant;
    private volatile String derniereErreur = "";
    private volatile Base base;

    Journal(SHMoney plugin, Base base) {
        this.plugin = plugin;
        this.base = base;
    }

    /** Le fil du journal, partagé avec le journal des banques d'île. */
    ScheduledExecutorService fil() {
        return fil;
    }

    void demarrer() {
        int ecriture = Math.max(2, plugin.reglages().ecritureSecondes);
        fil.scheduleWithFixedDelay(() -> garder(() -> trier(plugin.reglages().delaiMs)), 1, 1, TimeUnit.SECONDS);
        fil.scheduleWithFixedDelay(() -> garder(() -> ecrire(false)), ecriture, ecriture, TimeUnit.SECONDS);
        fil.scheduleWithFixedDelay(() -> garder(this::purger), 2, 360, TimeUnit.MINUTES);
    }

    /** Une tâche qui lance une exception n'est plus jamais relancée par l'ordonnanceur : elle est donc gardée ici. */
    private void garder(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Journal : " + e, e);
        }
    }

    /** Un changement de solde, depuis n'importe quel fil. */
    void noter(Mouvement m, long dureeNanos) {
        entrants.offer(m);
        recus.increment();
        nanos.add(dureeNanos);
    }

    /** Un objet vendu ou acheté, depuis n'importe quel fil, après le changement de solde qui l'a payé. */
    void noter(Vendu v) {
        entrants.offer(v);
        objets.increment();
    }

    void sansRegle(String plugin) {
        sansRegle.add(plugin);
    }

    private void trier(long delai) {
        Reglages r = plugin.reglages();
        long maintenant = System.currentTimeMillis();
        Entree e;
        while ((e = entrants.peek()) != null && maintenant - e.quand() >= delai) {
            entrants.poll();
            switch (e) {
                case Mouvement m -> ajouter(m, r);
                case Vendu v -> {
                    if (!recents.placer(v)) {
                        objetsPerdus.increment();
                    }
                }
            }
        }
        recents.oublier(maintenant);
        for (Iterator<Ligne> it = ouvertes.values().iterator(); it.hasNext(); ) {
            Ligne l = it.next();
            if (maintenant - l.fin > r.fusionMs || l.fin - l.debut >= r.ligneMaxMs) {
                fermees.add(l);
                it.remove();
            }
        }
    }

    private void ajouter(Mouvement m, Reglages r) {
        String detail = m.detail;
        String mot = m.mot;
        boolean entree = m.montant > 0;
        CleLigne k = new CleLigne(m.joueur, m.source, detail, mot, entree);
        Ligne l = ouvertes.get(k);
        if (l != null && (m.quand - l.fin > r.fusionMs || m.quand - l.debut > r.ligneMaxMs)) {
            fermees.add(l);
            ouvertes.remove(k);
            l = null;
        }
        if (l == null) {
            l = new Ligne(m.joueur, m.source, detail, mot, m.quand);
            ouvertes.put(k, l);
        }
        if (plugin.sources().aDetails(m.plugin)) {
            recents.noter(m, l);
        }
        l.fin = Math.max(l.fin, m.quand);
        l.montant += m.montant;
        l.nombre++;
        l.solde = m.solde;
        LocalDate jour = Instant.ofEpochMilli(m.quand).atZone(r.fuseau).toLocalDate();
        double[] t = ajouts.computeIfAbsent(new CleTotal(m.joueur, jour, m.source), x -> new double[3]);
        if (entree) {
            t[0] += m.montant;
        } else {
            t[1] -= m.montant;
        }
        t[2]++;
    }

    private void ecrire(boolean tout) {
        if (tout) {
            trier(0);
            fermees.addAll(ouvertes.values());
            ouvertes.clear();
        } else {
            trier(plugin.reglages().delaiMs);
        }
        if (fermees.isEmpty() && ajouts.isEmpty()) {
            return;
        }
        try {
            base.ecrire(fermees, ajouts);
            for (Ligne l : fermees) {
                l.ecrite = true;
            }
            fermees.clear();
            ajouts = new HashMap<>();
            derniereEcriture = System.currentTimeMillis();
            derniereErreur = "";
        } catch (SQLException e) {
            derniereErreur = String.valueOf(e.getMessage());
            long maintenant = System.currentTimeMillis();
            if (maintenant - derniereAlerte > 60_000) {
                derniereAlerte = maintenant;
                plugin.getLogger().warning("Journal non écrit, nouvel essai dans quelques secondes (" + fermees.size()
                        + " ligne(s) en attente) : " + e.getMessage());
            }
            // base perdue longtemps : les plus vieilles lignes sont abandonnées plutôt que de remplir la mémoire
            int trop = fermees.size() - 200_000;
            if (trop > 0) {
                fermees.subList(0, trop).clear();
            }
        }
    }

    private void purger() {
        Reglages r = plugin.reglages();
        LocalDate aujourdhui = LocalDate.now(r.fuseau);
        try {
            int n = base.purger(System.currentTimeMillis() - r.joursDetail * 86_400_000L, aujourdhui.minusDays(r.joursTotaux));
            if (n > 0) {
                plugin.getLogger().info("Journal : " + n + " ligne(s) trop ancienne(s) effacée(s).");
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Journal : nettoyage impossible (" + e.getMessage() + ").");
        }
    }

    /**
     * Les lignes d'un joueur (page à partir de « debut », « nombre » lignes, filtre 1 entrées / -1 sorties / 0 tout, une
     * source ou null pour toutes) et ses totaux par source. Sans base, seules les lignes encore en mémoire.
     */
    CompletableFuture<Instantane> instantane(UUID joueur, int filtre, String source, int debut, int nombre) {
        return CompletableFuture.supplyAsync(() -> {
            Reglages r = plugin.reglages();
            trier(r.delaiMs);
            LocalDate aujourdhui = LocalDate.now(r.fuseau);
            List<Base.LigneLue> toutes = new ArrayList<>();
            List<Ligne> memoire = new ArrayList<>(ouvertes.values());
            memoire.addAll(fermees);
            for (Ligne l : memoire) {
                if (l.joueur.equals(joueur) && garder(l.montant, filtre) && (source == null || l.source.equals(source))) {
                    toutes.add(l.lue());
                }
            }
            boolean horsLigne = false;
            Map<String, Base.Totaux> totaux = new HashMap<>();
            try {
                if (nombre > 0) {
                    long depuis = System.currentTimeMillis() - r.joursDetail * 86_400_000L;
                    toutes.addAll(base.lignes(joueur, filtre, source, debut + nombre + 1, depuis));
                }
                totaux = base.totaux(joueur, aujourdhui, 30);
            } catch (SQLException e) {
                horsLigne = true;
            }
            for (Map.Entry<CleTotal, double[]> e : ajouts.entrySet()) {
                if (e.getKey().joueur().equals(joueur)) {
                    totaux.computeIfAbsent(e.getKey().source(), k -> new Base.Totaux())
                            .ajouter(Base.periode(aujourdhui, e.getKey().jour()), e.getValue()[0], e.getValue()[1]);
                }
            }
            toutes.sort(Comparator.comparingLong(Base.LigneLue::fin).reversed());
            int fin = Math.min(toutes.size(), debut + nombre);
            List<Base.LigneLue> page = debut < fin ? new ArrayList<>(toutes.subList(debut, fin)) : List.of();
            return new Instantane(page, toutes.size() > debut + nombre, totaux, horsLigne);
        }, fil);
    }

    /** Les objets d'une ligne écrite de ce joueur ; vide si la ligne n'est plus là. */
    CompletableFuture<List<Objets.Objet>> objets(UUID joueur, long ligne) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return base.objets(joueur, ligne);
            } catch (SQLException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }, fil);
    }

    /** Un /pay reçu par un joueur hors ligne : gardé en base pour sa prochaine connexion. */
    void absence(UUID joueur, String de, double montant) {
        long quand = System.currentTimeMillis();
        if (fil.isShutdown()) {
            return;
        }
        fil.execute(() -> garder(() -> {
            Base b = base;
            if (b == null) {
                return;
            }
            try {
                b.noterAbsence(joueur, de, montant, quand);
            } catch (SQLException e) {
                plugin.getLogger().warning("Envoi hors ligne de " + de + " non gardé pour sa connexion : " + e.getMessage());
            }
        }));
    }

    /** Les envois reçus pendant l'absence du joueur et pas encore montrés. */
    CompletableFuture<List<Base.Recu>> absences(UUID joueur) {
        return CompletableFuture.supplyAsync(() -> {
            Base b = base;
            if (b == null) {
                return List.<Base.Recu>of();
            }
            try {
                return b.lireAbsences(joueur);
            } catch (SQLException e) {
                plugin.getLogger().warning("Envois reçus hors ligne illisibles : " + e.getMessage());
                return List.<Base.Recu>of();
            }
        }, fil);
    }

    /** Le joueur vient de voir ses envois reçus : ils sont retirés de la base, une seule fois. */
    void absenceMontree(UUID joueur, EnvoisRecus recus) {
        if (!recus.montre().compareAndSet(false, true) || fil.isShutdown()) {
            return;
        }
        fil.execute(() -> garder(() -> {
            Base b = base;
            if (b == null) {
                return;
            }
            try {
                b.oublierAbsences(joueur, recus.dernierId());
            } catch (SQLException e) {
                plugin.getLogger().warning("Envois reçus hors ligne déjà montrés, pas retirés de la base : " + e.getMessage());
            }
        }));
    }

    /** Les derniers joueurs à qui ce joueur a envoyé de l'argent (30 jours), du plus récent au plus ancien, sans doublon. */
    CompletableFuture<List<String>> destinataires(UUID joueur, String source, int nombre) {
        return CompletableFuture.supplyAsync(() -> {
            Reglages r = plugin.reglages();
            trier(r.delaiMs);
            Map<String, Long> vus = new HashMap<>();
            List<Ligne> memoire = new ArrayList<>(ouvertes.values());
            memoire.addAll(fermees);
            for (Ligne l : memoire) {
                if (l.joueur.equals(joueur) && l.source.equals(source) && l.montant < 0 && !l.detail.isEmpty()) {
                    vus.merge(l.detail, l.fin, Math::max);
                }
            }
            try {
                for (Object[] o : base.destinataires(joueur, source, nombre, System.currentTimeMillis() - r.joursDetail * 86_400_000L)) {
                    vus.merge((String) o[0], (Long) o[1], Math::max);
                }
            } catch (SQLException e) {
                // sans base : seulement ce qui est en mémoire
            }
            List<Map.Entry<String, Long>> l = new ArrayList<>(vus.entrySet());
            l.sort(Map.Entry.<String, Long>comparingByValue().reversed());
            List<String> out = new ArrayList<>();
            for (int k = 0; k < l.size() && k < nombre; k++) {
                out.add(l.get(k).getKey());
            }
            return out;
        }, fil);
    }

    private static boolean garder(double montant, int filtre) {
        return filtre == 0 || (filtre > 0 ? montant > 0 : montant < 0);
    }

    /** Tout le serveur sur N jours, par source : {entrées, sorties, nombre}. */
    CompletableFuture<Map<String, double[]>> bilan(int jours) {
        return CompletableFuture.supplyAsync(() -> {
            Reglages r = plugin.reglages();
            trier(r.delaiMs);
            LocalDate depuis = LocalDate.now(r.fuseau).minusDays(Math.max(0, jours - 1));
            Map<String, double[]> out;
            try {
                out = base.bilan(depuis);
            } catch (SQLException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
            for (Map.Entry<CleTotal, double[]> e : ajouts.entrySet()) {
                if (!e.getKey().jour().isBefore(depuis)) {
                    double[] t = out.computeIfAbsent(e.getKey().source(), k -> new double[3]);
                    t[0] += e.getValue()[0];
                    t[1] += e.getValue()[1];
                    t[2] += e.getValue()[2];
                }
            }
            return out;
        }, fil);
    }

    /**
     * Pour /shmoney statut : mouvements reçus, coût moyen d'un mouvement en µs depuis le démarrage et depuis le statut
     * précédent (sans les premiers appels, plus lents), plugins sans règle, état de la base, objets de ventes annoncés et
     * ceux qui n'ont pas trouvé leur paiement.
     */
    synchronized String[] etat() {
        long n = recus.sum();
        long ns = nanos.sum();
        double us = n == 0 ? 0 : ns / 1000.0 / n;
        long dn = n - recusAvant;
        double dus = dn == 0 ? 0 : (ns - nanosAvant) / 1000.0 / dn;
        recusAvant = n;
        nanosAvant = ns;
        return new String[]{String.valueOf(n), String.format(java.util.Locale.ROOT, "%.1f", us),
                sansRegle.isEmpty() ? "-" : String.join(", ", sansRegle), String.valueOf(entrants.size()),
                derniereEcriture == 0 ? "-" : String.valueOf((System.currentTimeMillis() - derniereEcriture) / 1000), derniereErreur,
                String.valueOf(dn), String.format(java.util.Locale.ROOT, "%.1f", dus), String.valueOf(objets.sum()),
                String.valueOf(objetsPerdus.sum())};
    }

    /** Arrêt : tout ce qui est en mémoire est écrit (10 s au plus), puis le fil s'arrête. */
    void arreter() {
        try {
            fil.submit(() -> garder(() -> ecrire(true))).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().warning("Journal : écriture finale incomplète (" + e + ").");
        }
        fil.shutdownNow();
    }
}
