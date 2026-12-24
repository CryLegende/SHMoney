package org.Cry_Legende.sHMoney;

import com.zaxxer.hikari.HikariConfig;
import org.bukkit.configuration.ConfigurationSection;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Les tables MariaDB, lues et écrites seulement par le fil du journal.
 *
 * <ul>
 *     <li>{@code banque} : les dépôts et retraits des banques d'île, par joueur ou une ligne par jour pour une source
 *     automatique ; {@code reperes} : les dates retenues une fois pour toutes (reprise de l'ancien historique).</li>
 *     <li>{@code lignes} : les mouvements d'argent d'un joueur, ceux d'une même source réunis s'ils se suivent de près, avec le
 *     petit mot d'un envoi et les objets d'une vente ({@link Objets}).</li>
 *     <li>{@code totaux} : par joueur, par jour et par source, ce qui est entré et sorti.</li>
 * </ul>
 * Toutes les tables ont la même collation, posée à la création (une base peut avoir une autre collation par défaut).
 */
final class Base {

    /** Longueur d'un petit mot en base. */
    static final int MOT_MAX = 40;
    private static final Pattern PREFIXE = Pattern.compile("[A-Za-z0-9_]{0,32}");
    private static final String TABLE = " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci";

    /**
     * Une ligne du journal. « detaillee » : elle a ses objets, donnés par « objets » tant qu'elle n'est pas en base (numéro 0),
     * à lire avec son numéro ensuite.
     */
    record LigneLue(long id, long debut, long fin, String source, String detail, String mot, double montant, int nombre, double solde,
                    boolean detaillee, List<Objets.Objet> objets) {
    }

    /** Ce qu'un joueur a gagné (g) et dépensé (d) dans une source, aujourd'hui, sur 7 et sur 30 jours. */
    static final class Totaux {
        final double[] gains = new double[3];
        final double[] depenses = new double[3];

        void ajouter(int periodeMax, double g, double d) {
            for (int i = periodeMax; i < 3; i++) {
                gains[i] += g;
                depenses[i] += d;
            }
        }
    }

    private final Connexions connexions;
    private final String lignes;
    private final String totaux;
    private final String absences;
    private final String banque;
    private final String reperes;
    /** Vrai une fois les tables vérifiées. */
    private volatile boolean pretes;

    Base(ConfigurationSection c) {
        String prefixe = c.getString("prefixe", "shmoney_");
        if (!PREFIXE.matcher(prefixe).matches()) {
            throw new IllegalArgumentException("base-de-donnees.prefixe : lettres, chiffres et _ seulement (" + prefixe + ")");
        }
        this.lignes = "`" + prefixe + "lignes`";
        this.totaux = "`" + prefixe + "totaux`";
        this.absences = "`" + prefixe + "absences`";
        this.banque = "`" + prefixe + "banque`";
        this.reperes = "`" + prefixe + "reperes`";
        HikariConfig h = new HikariConfig();
        h.setDriverClassName("org.mariadb.jdbc.Driver");
        h.setJdbcUrl("jdbc:mariadb://" + c.getString("hote", "localhost") + ":" + c.getInt("port", 3306) + "/"
                + c.getString("base", "Opale") + "?useBulkStmts=true&rewriteBatchedStatements=true");
        h.setUsername(c.getString("utilisateur", "Serveur"));
        h.setPassword(c.getString("mot-de-passe", ""));
        h.setMaximumPoolSize(Math.max(1, c.getInt("connexions", 2)));
        h.setMinimumIdle(1);
        h.setConnectionTimeout(5000);
        h.setPoolName("SHMoney");
        this.connexions = new Connexions(h);
    }

    /** Une connexion ; les tables manquantes sont créées à la première qui répond. */
    private Connection connexion() throws SQLException {
        Connection co = connexions.prendre();
        if (!pretes) {
            try {
                creerTables(co);
                pretes = true;
            } catch (SQLException e) {
                co.close();
                throw e;
            }
        }
        return co;
    }

    /** Vérifie que la base répond et que ses tables sont là. */
    void verifier() throws SQLException {
        connexion().close();
    }

    private void creerTables(Connection co) throws SQLException {
        try (Statement s = co.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + lignes + " ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "joueur CHAR(36) NOT NULL,"
                    + "debut BIGINT NOT NULL,"
                    + "fin BIGINT NOT NULL,"
                    + "source VARCHAR(32) NOT NULL,"
                    + "detail VARCHAR(64) NOT NULL DEFAULT '',"
                    + "montant DECIMAL(20,2) NOT NULL,"
                    + "nombre INT NOT NULL,"
                    + "solde DECIMAL(20,2) NOT NULL,"
                    + "KEY joueur_fin (joueur, fin),"
                    + "KEY fin (fin))" + TABLE);
            // ajoutées à la fin de la table : immédiat, les lignes déjà là ne sont pas réécrites
            s.executeUpdate("ALTER TABLE " + lignes
                    + " ADD COLUMN IF NOT EXISTS mot VARCHAR(" + MOT_MAX + ") NOT NULL DEFAULT '',"
                    + " ADD COLUMN IF NOT EXISTS objets BLOB NULL");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + totaux + " ("
                    + "joueur CHAR(36) NOT NULL,"
                    + "jour DATE NOT NULL,"
                    + "source VARCHAR(32) NOT NULL,"
                    + "gains DECIMAL(20,2) NOT NULL DEFAULT 0,"
                    + "depenses DECIMAL(20,2) NOT NULL DEFAULT 0,"
                    + "nombre INT NOT NULL DEFAULT 0,"
                    + "PRIMARY KEY (joueur, jour, source),"
                    + "KEY jour (jour))" + TABLE);
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + absences + " ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "joueur CHAR(36) NOT NULL,"
                    + "de VARCHAR(16) NOT NULL,"
                    + "montant DECIMAL(20,2) NOT NULL,"
                    + "quand BIGINT NOT NULL,"
                    + "KEY joueur (joueur))" + TABLE);
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + banque + " ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "ile CHAR(36) NOT NULL,"
                    + "debut BIGINT NOT NULL,"
                    + "fin BIGINT NOT NULL,"
                    + "source VARCHAR(32) NOT NULL,"
                    + "joueur CHAR(36) NULL,"
                    + "entree TINYINT(1) NOT NULL,"
                    + "montant DECIMAL(20,2) NOT NULL,"
                    + "nombre INT NOT NULL,"
                    + "groupe VARCHAR(100) NULL,"
                    + "UNIQUE KEY groupe (groupe),"
                    + "KEY ile_fin (ile, fin),"
                    + "KEY fin (fin))" + TABLE);
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + reperes + " ("
                    + "nom VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "valeur BIGINT NOT NULL)" + TABLE);
        }
    }

    // ------------------------------------------------------------------ banque d'île

    /**
     * Écrit des lignes de banque en une transaction : les lignes par joueur sont insérées, les morceaux d'une ligne du jour
     * (même groupe) s'ajoutent à elle. Avec un repère, il est posé dans la même transaction.
     */
    void ecrireBanque(Collection<RegroupementBanque.Ligne> lignesBanque, String repere, long valeurRepere) throws SQLException {
        try (Connection co = connexion()) {
            co.setAutoCommit(false);
            try {
                if (!lignesBanque.isEmpty()) {
                    try (PreparedStatement ps = co.prepareStatement("INSERT INTO " + banque
                            + " (ile, debut, fin, source, joueur, entree, montant, nombre, groupe) VALUES (?,?,?,?,?,?,?,?,?)"
                            + " ON DUPLICATE KEY UPDATE debut = LEAST(debut, VALUES(debut)), fin = GREATEST(fin, VALUES(fin)),"
                            + " montant = montant + VALUES(montant), nombre = nombre + VALUES(nombre)")) {
                        int n = 0;
                        for (RegroupementBanque.Ligne l : lignesBanque) {
                            ps.setString(1, l.ile.toString());
                            ps.setLong(2, l.debut);
                            ps.setLong(3, l.fin);
                            ps.setString(4, l.source.length() > 32 ? l.source.substring(0, 32) : l.source);
                            ps.setString(5, l.joueur == null ? null : l.joueur.toString());
                            ps.setBoolean(6, l.entree);
                            ps.setBigDecimal(7, BigDecimal.valueOf(l.montant).setScale(2, java.math.RoundingMode.HALF_UP));
                            ps.setInt(8, l.nombre);
                            ps.setString(9, l.groupe);
                            ps.addBatch();
                            if (++n % 2000 == 0) {
                                ps.executeBatch();
                            }
                        }
                        ps.executeBatch();
                    }
                }
                if (repere != null) {
                    try (PreparedStatement ps = co.prepareStatement("INSERT INTO " + reperes + " (nom, valeur) VALUES (?, ?)"
                            + " ON DUPLICATE KEY UPDATE valeur = VALUES(valeur)")) {
                        ps.setString(1, repere);
                        ps.setLong(2, valeurRepere);
                        ps.executeUpdate();
                    }
                }
                co.commit();
            } catch (SQLException e) {
                co.rollback();
                throw e;
            } finally {
                co.setAutoCommit(true);
            }
        }
    }

    /**
     * Les lignes de la banque d'une île, plus récentes d'abord ; filtre 1 = par joueur (membres, casino, staff),
     * 2 = automatiques (une ligne par jour), 0 = tout.
     */
    List<RegroupementBanque.Lue> lignesBanque(UUID ile, int filtre, int nombre, long depuis) throws SQLException {
        String quoi = filtre == 1 ? " AND groupe IS NULL" : filtre == 2 ? " AND groupe IS NOT NULL" : "";
        List<RegroupementBanque.Lue> out = new ArrayList<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT debut, fin, source, joueur, entree, montant, nombre, groupe FROM "
                     + banque + " WHERE ile = ? AND fin >= ?" + quoi + " ORDER BY fin DESC LIMIT ?")) {
            ps.setString(1, ile.toString());
            ps.setLong(2, depuis);
            ps.setInt(3, nombre);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String j = rs.getString(4);
                    out.add(new RegroupementBanque.Lue(rs.getLong(1), rs.getLong(2), rs.getString(3),
                            j == null ? null : UUID.fromString(j), rs.getBoolean(5), rs.getBigDecimal(6).doubleValue(),
                            rs.getInt(7), rs.getString(8)));
                }
            }
        }
        return out;
    }

    /** Les montants de la banque d'une île depuis « depuis », pour son bilan : {source, entrée, fin, montant}. */
    List<RegroupementBanque.Lue> montantsBanque(UUID ile, long depuis) throws SQLException {
        List<RegroupementBanque.Lue> out = new ArrayList<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT source, entree, fin, montant FROM " + banque
                     + " WHERE ile = ? AND fin >= ?")) {
            ps.setString(1, ile.toString());
            ps.setLong(2, depuis);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long fin = rs.getLong(3);
                    out.add(new RegroupementBanque.Lue(fin, fin, rs.getString(1), null, rs.getBoolean(2),
                            rs.getBigDecimal(4).doubleValue(), 0, null));
                }
            }
        }
        return out;
    }

    /** Ce qui est entré dans chaque banque depuis « depuis », par île et par source. */
    Map<UUID, Map<String, Double>> entreesBanque(long depuis) throws SQLException {
        Map<UUID, Map<String, Double>> out = new HashMap<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT ile, source, SUM(montant) FROM " + banque
                     + " WHERE fin >= ? AND entree = 1 GROUP BY ile, source")) {
            ps.setLong(1, depuis);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.computeIfAbsent(UUID.fromString(rs.getString(1)), k -> new HashMap<>())
                            .put(rs.getString(2), rs.getBigDecimal(3).doubleValue());
                }
            }
        }
        return out;
    }

    /** La valeur d'un repère, ou null s'il n'est pas posé. */
    Long repere(String nom) throws SQLException {
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT valeur FROM " + reperes + " WHERE nom = ?")) {
            ps.setString(1, nom);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    /** Pose un repère s'il ne l'est pas encore ; rend sa valeur (l'ancienne s'il l'était). */
    long poserRepereSiAbsent(String nom, long valeur) throws SQLException {
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("INSERT IGNORE INTO " + reperes + " (nom, valeur) VALUES (?, ?)")) {
            ps.setString(1, nom);
            ps.setLong(2, valeur);
            ps.executeUpdate();
        }
        Long v = repere(nom);
        return v == null ? valeur : v;
    }

    /** Efface les lignes de banque trop anciennes, par paquets. */
    int purgerBanque(long avant) throws SQLException {
        int n = 0;
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("DELETE FROM " + banque + " WHERE fin < ? LIMIT 5000")) {
            ps.setLong(1, avant);
            int k;
            do {
                k = ps.executeUpdate();
                n += k;
            } while (k == 5000);
        }
        return n;
    }

    /** Écrit des lignes et ajoute des totaux, en une transaction. */
    void ecrire(List<Journal.Ligne> nouvelles, Map<Journal.CleTotal, double[]> ajouts) throws SQLException {
        try (Connection co = connexion()) {
            co.setAutoCommit(false);
            try {
                if (!nouvelles.isEmpty()) {
                    try (PreparedStatement ps = co.prepareStatement("INSERT INTO " + lignes
                            + " (joueur, debut, fin, source, detail, montant, nombre, solde, mot, objets) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                        for (Journal.Ligne l : nouvelles) {
                            ps.setString(1, l.joueur.toString());
                            ps.setLong(2, l.debut);
                            ps.setLong(3, l.fin);
                            ps.setString(4, l.source);
                            ps.setString(5, l.detail.length() > 64 ? l.detail.substring(0, 64) : l.detail);
                            ps.setBigDecimal(6, BigDecimal.valueOf(l.montant).setScale(2, java.math.RoundingMode.HALF_UP));
                            ps.setInt(7, l.nombre);
                            ps.setBigDecimal(8, BigDecimal.valueOf(l.solde).setScale(2, java.math.RoundingMode.HALF_UP));
                            ps.setString(9, l.mot.length() > MOT_MAX ? l.mot.substring(0, MOT_MAX) : l.mot);
                            ps.setBytes(10, l.objets == null ? null : l.objets.encoder());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
                if (!ajouts.isEmpty()) {
                    try (PreparedStatement ps = co.prepareStatement("INSERT INTO " + totaux
                            + " (joueur, jour, source, gains, depenses, nombre) VALUES (?,?,?,?,?,?)"
                            + " ON DUPLICATE KEY UPDATE gains = gains + VALUES(gains), depenses = depenses + VALUES(depenses),"
                            + " nombre = nombre + VALUES(nombre)")) {
                        for (Map.Entry<Journal.CleTotal, double[]> e : ajouts.entrySet()) {
                            Journal.CleTotal k = e.getKey();
                            ps.setString(1, k.joueur().toString());
                            ps.setDate(2, Date.valueOf(k.jour()));
                            ps.setString(3, k.source());
                            ps.setBigDecimal(4, BigDecimal.valueOf(e.getValue()[0]).setScale(2, java.math.RoundingMode.HALF_UP));
                            ps.setBigDecimal(5, BigDecimal.valueOf(e.getValue()[1]).setScale(2, java.math.RoundingMode.HALF_UP));
                            ps.setInt(6, (int) e.getValue()[2]);
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
                co.commit();
            } catch (SQLException e) {
                co.rollback();
                throw e;
            } finally {
                co.setAutoCommit(true);
            }
        }
    }

    /** Les lignes d'un joueur, plus récentes d'abord ; filtre 1 = entrées, -1 = sorties, 0 = tout ; une source, ou null. */
    List<LigneLue> lignes(UUID joueur, int filtre, String quelle, int nombre, long depuis) throws SQLException {
        String signe = filtre > 0 ? " AND montant > 0" : filtre < 0 ? " AND montant < 0" : "";
        List<LigneLue> out = new ArrayList<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT id, debut, fin, source, detail, mot, montant, nombre, solde,"
                     + " objets IS NOT NULL FROM " + lignes + " WHERE joueur = ? AND fin >= ?" + signe
                     + (quelle == null ? "" : " AND source = ?") + " ORDER BY fin DESC LIMIT ?")) {
            int i = 1;
            ps.setString(i++, joueur.toString());
            ps.setLong(i++, depuis);
            if (quelle != null) {
                ps.setString(i++, quelle);
            }
            ps.setInt(i, nombre);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new LigneLue(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5), rs.getString(6),
                            rs.getBigDecimal(7).doubleValue(), rs.getInt(8), rs.getBigDecimal(9).doubleValue(), rs.getBoolean(10), null));
                }
            }
        }
        return out;
    }

    /** Les objets d'une ligne de ce joueur, vide s'il n'y en a pas. */
    List<Objets.Objet> objets(UUID joueur, long ligne) throws SQLException {
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT objets FROM " + lignes + " WHERE id = ? AND joueur = ?")) {
            ps.setLong(1, ligne);
            ps.setString(2, joueur.toString());
            try (ResultSet rs = ps.executeQuery()) {
                byte[] octets = rs.next() ? rs.getBytes(1) : null;
                return octets == null ? List.of() : Objets.decoder(octets);
            } catch (IllegalArgumentException e) {
                throw new SQLException("ligne " + ligne + " : " + e.getMessage(), e);
            }
        }
    }

    /** Les joueurs à qui ce joueur a envoyé de l'argent (détail des lignes d'envoi), du plus récent au plus ancien : {nom, quand}. */
    List<Object[]> destinataires(UUID joueur, String quelle, int nombre, long depuis) throws SQLException {
        List<Object[]> out = new ArrayList<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT detail, MAX(fin) m FROM " + lignes
                     + " WHERE joueur = ? AND source = ? AND montant < 0 AND detail <> '' AND fin >= ? GROUP BY detail ORDER BY m DESC LIMIT ?")) {
            ps.setString(1, joueur.toString());
            ps.setString(2, quelle);
            ps.setLong(3, depuis);
            ps.setInt(4, nombre);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Object[]{rs.getString(1), rs.getLong(2)});
                }
            }
        }
        return out;
    }

    /** Un envoi reçu par un joueur hors ligne, montré à sa prochaine connexion. */
    void noterAbsence(UUID joueur, String de, double montant, long quand) throws SQLException {
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("INSERT INTO " + absences + " (joueur, de, montant, quand) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, joueur.toString());
            ps.setString(2, de);
            ps.setBigDecimal(3, BigDecimal.valueOf(montant));
            ps.setLong(4, quand);
            ps.executeUpdate();
        }
    }

    /** Un envoi reçu hors ligne : son numéro, qui l'a envoyé, combien. */
    record Recu(long id, String de, double montant) {
    }

    /** Les envois reçus hors ligne par ce joueur et pas encore montrés, du plus ancien au plus récent. */
    List<Recu> lireAbsences(UUID joueur) throws SQLException {
        List<Recu> out = new ArrayList<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT id, de, montant FROM " + absences + " WHERE joueur = ? ORDER BY id")) {
            ps.setString(1, joueur.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Recu(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3).doubleValue()));
                }
            }
        }
        return out;
    }

    /** Retire de la table les envois montrés à ce joueur, jusqu'à ce numéro compris. */
    void oublierAbsences(UUID joueur, long dernierId) throws SQLException {
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("DELETE FROM " + absences + " WHERE joueur = ? AND id <= ?")) {
            ps.setString(1, joueur.toString());
            ps.setLong(2, dernierId);
            ps.executeUpdate();
        }
    }

    /** Totaux d'un joueur par source (null = tout le serveur) : jour 0 = aujourd'hui, 1 = 7 jours, 2 = 30 jours. */
    Map<String, Totaux> totaux(UUID joueur, LocalDate aujourdhui, int jours) throws SQLException {
        Map<String, Totaux> out = new HashMap<>();
        String qui = joueur == null ? "" : "joueur = ? AND ";
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT source, jour, SUM(gains), SUM(depenses) FROM " + totaux
                     + " WHERE " + qui + "jour >= ? GROUP BY source, jour")) {
            int i = 1;
            if (joueur != null) {
                ps.setString(i++, joueur.toString());
            }
            ps.setDate(i, Date.valueOf(aujourdhui.minusDays(Math.max(29, jours - 1))));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LocalDate jour = rs.getDate(2).toLocalDate();
                    out.computeIfAbsent(rs.getString(1), k -> new Totaux())
                            .ajouter(periode(aujourdhui, jour), rs.getBigDecimal(3).doubleValue(), rs.getBigDecimal(4).doubleValue());
                }
            }
        }
        return out;
    }

    /** 0 si aujourd'hui, 1 si dans les 7 derniers jours, 2 sinon. */
    static int periode(LocalDate aujourdhui, LocalDate jour) {
        long ecart = aujourdhui.toEpochDay() - jour.toEpochDay();
        return ecart <= 0 ? 0 : ecart < 7 ? 1 : 2;
    }

    /** Totaux de tout le serveur par source sur N jours : {entrées, sorties, nombre}. */
    Map<String, double[]> bilan(LocalDate depuis) throws SQLException {
        Map<String, double[]> out = new HashMap<>();
        try (Connection co = connexion();
             PreparedStatement ps = co.prepareStatement("SELECT source, SUM(gains), SUM(depenses), SUM(nombre) FROM " + totaux
                     + " WHERE jour >= ? GROUP BY source")) {
            ps.setDate(1, Date.valueOf(depuis));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.put(rs.getString(1), new double[]{rs.getBigDecimal(2).doubleValue(), rs.getBigDecimal(3).doubleValue(), rs.getLong(4)});
                }
            }
        }
        return out;
    }

    /** Efface les lignes et les totaux trop anciens, par paquets. */
    int purger(long lignesAvant, LocalDate totauxAvant) throws SQLException {
        int n = 0;
        try (Connection co = connexion()) {
            try (PreparedStatement ps = co.prepareStatement("DELETE FROM " + lignes + " WHERE fin < ? LIMIT 5000")) {
                ps.setLong(1, lignesAvant);
                int k;
                do {
                    k = ps.executeUpdate();
                    n += k;
                } while (k == 5000);
            }
            try (PreparedStatement ps = co.prepareStatement("DELETE FROM " + totaux + " WHERE jour < ? LIMIT 5000")) {
                ps.setDate(1, Date.valueOf(totauxAvant));
                int k;
                do {
                    k = ps.executeUpdate();
                    n += k;
                } while (k == 5000);
            }
        }
        return n;
    }

    void fermer() {
        connexions.fermer();
    }
}
