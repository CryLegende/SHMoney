package org.Cry_Legende.sHMoney;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Les valeurs de config.yml, lues une fois (et à chaque /shmoney reload). */
final class Reglages {

    /** Un son : clé Minecraft (« item.book.page_turn »), volume, hauteur ; clé vide = muet. */
    record Son(String cle, float volume, float hauteur) {
        void jouer(Player p) {
            if (!cle.isEmpty()) {
                p.playSound(p.getLocation(), cle, volume, hauteur);
            }
        }
    }

    final ZoneId fuseau;
    final long fusionMs;
    final long ligneMaxMs;
    final int ecritureSecondes;
    final long delaiMs = 250;
    final int joursDetail;
    final int joursTotaux;
    final Set<String> pluginsIgnores;

    final BigDecimal seuilConfirmation;
    final int confirmationSecondes;
    final BigDecimal maximum;
    final Set<String> commandesEnvoi;
    final String motConfirmer;
    final String commandeMenu;
    /** Longueur d'un petit mot ; 0 = pas de petit mot. */
    final int motLongueur;

    final long demandeMs;
    final long demandeAttenteMs;
    final long demandeReposMs;
    final int demandeRecuesMax;

    /** Un bouton sous la ligne de /money <joueur> : la commande, la permission si l'autre joueur est connecté, celle s'il ne l'est pas. */
    record Bouton(String id, String commande, String permission, String permissionAbsent) {
    }

    final List<Bouton> boutonsSolde;

    final boolean dialoguesActifs;
    final int protocoleMin;
    final boolean aveugler;

    final int banqueGarderJours;
    final long banqueFusionMs;
    final Set<String> banqueParJoueur;
    final Set<String> banqueCommandes;
    final String banqueMotMoney;

    final String palier;
    final String ile;
    final String banque;

    final boolean absenceMessage;

    final Son sonClic;
    final Son sonOk;
    final Son sonErreur;
    final Son sonDemande;

    private Reglages(YamlConfiguration c) {
        try {
            fuseau = ZoneId.of(c.getString("journal.fuseau", "Europe/Paris"));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("journal.fuseau inconnu (" + c.getString("journal.fuseau") + ")");
        }
        fusionMs = Math.max(0, c.getInt("journal.fusion-secondes", 60)) * 1000L;
        ligneMaxMs = Math.max(1, c.getInt("journal.ligne-max-minutes", 10)) * 60_000L;
        ecritureSecondes = Math.max(2, c.getInt("journal.ecriture-secondes", 10));
        joursDetail = Math.max(1, c.getInt("journal.jours-detail", 30));
        joursTotaux = Math.max(31, c.getInt("journal.jours-totaux", 365));
        Set<String> ignores = new HashSet<>(List.of("Essentials", "Vault", "SHMoney"));
        ignores.addAll(c.getStringList("journal.plugins-ignores"));
        pluginsIgnores = ignores;

        seuilConfirmation = montant(c, "envoi.confirmation-au-dessus", "1000000");
        confirmationSecondes = Math.max(10, c.getInt("envoi.confirmation-secondes", 60));
        maximum = montant(c, "envoi.maximum", "100000000000");
        Set<String> cmds = new HashSet<>();
        for (String s : c.getStringList("envoi.commandes")) {
            cmds.add(s.toLowerCase(Locale.ROOT));
        }
        if (cmds.isEmpty()) {
            cmds.add("pay");
        }
        commandesEnvoi = cmds;
        motConfirmer = c.getString("envoi.mot-confirmer", "confirmer").toLowerCase(Locale.ROOT);
        String menu = c.getString("envoi.commande-du-menu", "pay").trim();
        commandeMenu = menu.startsWith("/") ? menu.substring(1) : menu.isEmpty() ? "pay" : menu;
        motLongueur = Math.max(0, Math.min(Base.MOT_MAX, c.getInt("envoi.mot-longueur", Base.MOT_MAX)));

        demandeMs = Math.max(10, c.getInt("demande.duree-secondes", 120)) * 1000L;
        demandeAttenteMs = Math.max(0, c.getInt("demande.attente-secondes", 30)) * 1000L;
        demandeReposMs = Math.max(0, c.getInt("demande.repos-minutes", 10)) * 60_000L;
        demandeRecuesMax = Math.max(1, c.getInt("demande.recues-max", 3));

        List<Bouton> boutons = new ArrayList<>();
        ConfigurationSection b = c.getConfigurationSection("boutons-solde");
        if (b != null) {
            for (String id : b.getKeys(false)) {
                String commande = commandeTapee(b.getString(id + ".commande", ""));
                if (!commande.isEmpty()) {
                    boutons.add(new Bouton(id, commande, b.getString(id + ".permission", "").trim(),
                            b.getString(id + ".permission-absent", "").trim()));
                }
            }
        }
        boutonsSolde = List.copyOf(boutons);

        dialoguesActifs = c.getBoolean("dialogues.actif", true);
        protocoleMin = c.getInt("dialogues.min-protocol", 771);
        aveugler = c.getBoolean("dialogues.aveugler-pendant-dialogues", true);

        banqueGarderJours = Math.max(1, c.getInt("banque.garder-jours", 90));
        banqueFusionMs = Math.max(0, c.getInt("banque.fusion-minutes", 10)) * 60_000L;
        banqueParJoueur = Set.copyOf(c.getStringList("banque.par-joueur"));
        Set<String> commandes = new HashSet<>();
        for (String s : c.getStringList("banque.commandes")) {
            String n = commande(s);
            if (!n.isEmpty()) {
                commandes.add(n);
            }
        }
        banqueCommandes = Set.copyOf(commandes);
        banqueMotMoney = c.getString("banque.mot-money", "banque").trim().toLowerCase(Locale.ROOT);

        palier = c.getString("menu.palier", "%shcalc_palier_joueur%");
        ile = c.getString("menu.ile", "%superior_island_exists%");
        banque = c.getString("menu.banque", "%superior_island_bank_raw%");

        absenceMessage = c.getBoolean("absence.message", true);

        sonClic = son(c.getConfigurationSection("sons.clic"), "item.book.page_turn", 0.8f, 1f);
        sonOk = son(c.getConfigurationSection("sons.ok"), "entity.experience_orb.pickup", 0.7f, 1.2f);
        sonErreur = son(c.getConfigurationSection("sons.erreur"), "block.note_block.bass", 0.8f, 0.7f);
        sonDemande = son(c.getConfigurationSection("sons.demande"), "block.note_block.pling", 0.6f, 1.5f);
    }

    /** Une commande écrite avec ou sans son /, telle qu'un joueur la lance. */
    private static String commandeTapee(String texte) {
        String t = texte.trim();
        return t.startsWith("/") ? t.substring(1).trim() : t;
    }

    /** Une commande tapée, comparable : sans le /, en minuscules, les espaces en trop retirés. */
    static String commande(String texte) {
        String t = texte.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("/")) {
            t = t.substring(1);
        }
        return t.replaceAll("\\s+", " ").trim();
    }

    static Reglages lire(YamlConfiguration c) {
        return new Reglages(c);
    }

    private static BigDecimal montant(YamlConfiguration c, String cle, String defaut) {
        String brut = String.valueOf(c.get(cle, defaut)).trim();
        try {
            BigDecimal v = new BigDecimal(brut);
            if (v.signum() < 0) {
                throw new NumberFormatException();
            }
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(cle + " : nombre positif attendu (" + brut + ")");
        }
    }

    private static Son son(ConfigurationSection s, String cle, float volume, float hauteur) {
        if (s == null) {
            return new Son(cle, volume, hauteur);
        }
        return new Son(s.getString("son", cle).toLowerCase(Locale.ROOT), (float) s.getDouble("volume", volume), (float) s.getDouble("hauteur", hauteur));
    }
}
