package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import org.Cry_Legende.sHMoney.api.MotEnvoyeEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /money demander, payer et refuser : un joueur demande une somme à un autre, qui la reçoit dans son chat avec un bouton pour
 * la payer, un pour la refuser et un pour la refuser sans le dire. Payer lance le /pay du joueur, avec ses règles et sa
 * confirmation au-dessus du seuil ; la demande est retirée juste avant, elle ne se paie donc pas deux fois. Fil principal.
 */
final class ServiceDemandes {

    static final String DEMANDER = "demander";
    static final String PAYER = "payer";
    static final String REFUSER = "refuser";
    static final List<String> SOUS_COMMANDES = List.of(DEMANDER, PAYER, REFUSER);
    /** « /money refuser Pseudo silence » : le bouton « Refuser en silence ». */
    private static final String SILENCE = "silence";

    private final SHMoney plugin;
    private final Demandes demandes = new Demandes();

    ServiceDemandes(SHMoney plugin) {
        this.plugin = plugin;
    }

    void commande(Player p, String[] args) {
        if (!p.hasPermission("shmoney.demander")) {
            plugin.textes().envoyer(p, "commande.permission");
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case PAYER -> payer(p, args);
            case REFUSER -> refuser(p, args);
            default -> demander(p, args);
        }
    }

    // ------------------------------------------------------------------ demander

    private void demander(Player p, String[] args) {
        if (args.length == 1) {
            plugin.menus().ouvrir(p, Menus.DEMANDER, 0, 0);
            return;
        }
        String nom = args[1];
        if (args.length == 2) {
            Player vise = visible(p, nom);
            if (vise == null) {
                refus(p, "demande.absent", "joueur", nom);
            } else if (vise.equals(p)) {
                refus(p, "demande.soi-meme");
            } else {
                plugin.fenetres().demander(p, vise.getName());
            }
            return;
        }
        Saisie s = plugin.envoi().lire(p, args, 2);
        if (s.etat() != Saisie.Etat.OK) {
            refus(p, s.etat() == Saisie.Etat.AMBIGU ? "mot.montant-ambigu" : "demande.montant-illisible");
            return;
        }
        String mot = plugin.reglages().motLongueur == 0 ? "" : Saisie.mot(s.mot());
        if (mot.isEmpty()) {
            envoyer(p, nom, s.montant(), "");
        } else if (plugin.envoi().motPossible(p, mot)) {
            plugin.muets().demander(p, muet -> {
                if (muet) {
                    refus(p, "mot.muet");
                } else {
                    envoyer(p, nom, s.montant(), mot);
                }
            });
        }
    }

    private void envoyer(Player p, String nom, BigDecimal montant, String mot) {
        Player vise = visible(p, nom);
        if (vise == null) {
            refus(p, "demande.absent", "joueur", nom);
            return;
        }
        if (vise.equals(p)) {
            refus(p, "demande.soi-meme");
            return;
        }
        if (plugin.ignore(vise.getUniqueId(), p)) {
            refus(p, "demande.ne-recoit-pas", "joueur", vise.getName());
            return;
        }
        if (plugin.aIgnore(p, vise.getUniqueId())) {
            refus(p, "demande.vous-ignorez", "joueur", vise.getName());
            return;
        }
        Reglages r = plugin.reglages();
        long maintenant = System.currentTimeMillis();
        Demandes.Demande d = new Demandes.Demande(p.getUniqueId(), p.getName(), vise.getUniqueId(), vise.getName(), montant, mot,
                maintenant + r.demandeMs);
        Demandes.Reponse reponse = demandes.demander(d, maintenant, r.demandeAttenteMs, r.demandeRecuesMax);
        if (reponse.refus() != null) {
            refuse(p, vise.getName(), reponse);
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> terme(d), r.demandeMs / 50 + 1);
        Textes t = plugin.textes();
        String somme = Montants.nombre(montant.doubleValue());
        t.envoyer(p, "demande.envoyee", "joueur", vise.getName(), "montant", somme);
        t.envoyer(vise, "demande.recue", "joueur", p.getName(), "montant", somme);
        if (!mot.isEmpty()) {
            t.envoyerMot(p, "mot.ligne", mot);
            t.envoyerMot(vise, "mot.ligne", mot);
        }
        String debut = "money ";
        List<Component> boutons = List.of(
                t.bouton(t.texte("demande.boutons.payer"), debut + PAYER + " " + p.getName() + " " + Montants.brut(montant)),
                t.bouton(t.texte("demande.boutons.refuser"), debut + REFUSER + " " + p.getName()),
                t.bouton(t.texte("demande.boutons.silence"), debut + REFUSER + " " + p.getName() + " " + SILENCE));
        vise.sendMessage(t.boutons(t.texte("demande.ligne-boutons"), t.texte("demande.separateur"), boutons));
        r.sonDemande.jouer(vise);
        if (!mot.isEmpty()) {
            Bukkit.getPluginManager().callEvent(new MotEnvoyeEvent(p, vise.getName(), mot));
        }
    }

    private void refuse(Player p, String nom, Demandes.Reponse reponse) {
        switch (reponse.refus()) {
            case DEJA -> refus(p, "demande.deja-envoyee", "joueur", nom);
            case ATTENTE -> refus(p, "demande.attente", "secondes", String.valueOf((reponse.resteMs() + 999) / 1000));
            case REPOS -> refus(p, "demande.repos", "joueur", nom, "minutes", String.valueOf((reponse.resteMs() + 59_999) / 60_000));
            case TROP_RECUES -> refus(p, "demande.trop-recues", "joueur", nom);
        }
    }

    /** Une demande restée sans réponse (ou refusée en silence) jusqu'à son terme : celui qui l'a faite le sait. */
    private void terme(Demandes.Demande d) {
        if (demandes.terminer(d, System.currentTimeMillis(), plugin.reglages().demandeReposMs)) {
            Player p = Bukkit.getPlayer(d.de());
            if (p != null) {
                plugin.textes().envoyer(p, "demande.expiree", "joueur", d.nomA());
            }
        }
    }

    // ------------------------------------------------------------------ répondre

    private void payer(Player p, String[] args) {
        Demandes.Demande d = recue(p, args);
        if (d == null) {
            return;
        }
        if (args.length > 2 && !d.porte(args[2])) {
            refus(p, "demande.aucune-de", "joueur", d.nomDe());
            return;
        }
        double solde = plugin.economie().getBalance(p);
        if (solde < d.montant().doubleValue()) {
            refus(p, "demande.fonds", "manque", Montants.nombre(d.montant().doubleValue() - solde));
            return;
        }
        if (!demandes.prendre(d, System.currentTimeMillis())) {
            refus(p, "demande.aucune-de", "joueur", d.nomDe());
            return;
        }
        p.chat("/" + plugin.reglages().commandeMenu + " " + d.nomDe() + " " + Montants.brut(d.montant()));
    }

    private void refuser(Player p, String[] args) {
        Demandes.Demande d = recue(p, args);
        if (d == null) {
            return;
        }
        boolean silence = args.length > 2 && args[2].equalsIgnoreCase(SILENCE);
        if (!demandes.refuser(d, silence, System.currentTimeMillis(), plugin.reglages().demandeReposMs)) {
            refus(p, "demande.aucune-de", "joueur", d.nomDe());
            return;
        }
        Textes t = plugin.textes();
        t.envoyer(p, silence ? "demande.refusee-silence" : "demande.refusee", "joueur", d.nomDe());
        Player de = silence ? null : Bukkit.getPlayer(d.de());
        if (de != null) {
            t.envoyer(de, "demande.refusee-par", "joueur", p.getName(), "montant", Montants.nombre(d.montant().doubleValue()));
            plugin.reglages().sonErreur.jouer(de);
        }
    }

    /** La demande visée par la commande : celle du joueur nommé, ou la seule en cours. Null (et dit) s'il n'y en a pas. */
    private Demandes.Demande recue(Player p, String[] args) {
        List<Demandes.Demande> l = demandes.recues(p.getUniqueId(), System.currentTimeMillis());
        if (args.length > 1) {
            for (Demandes.Demande d : l) {
                if (d.nomDe().equalsIgnoreCase(args[1])) {
                    return d;
                }
            }
            refus(p, "demande.aucune-de", "joueur", args[1]);
            return null;
        }
        if (l.size() == 1) {
            return l.get(0);
        }
        refus(p, l.isEmpty() ? "demande.aucune" : "demande.plusieurs");
        return null;
    }

    /** Les joueurs dont ce joueur a une demande en cours, pour la complétion. */
    List<String> demandeurs(Player p) {
        return demandes.recues(p.getUniqueId(), System.currentTimeMillis()).stream().map(Demandes.Demande::nomDe).toList();
    }

    void payee(UUID payeur, UUID recu, BigDecimal montant) {
        demandes.payee(payeur, recu, montant);
    }

    void depart(UUID joueur) {
        demandes.depart(joueur);
    }

    /** Un joueur connecté que « p » voit, par son pseudo ou le début de son pseudo. */
    private static Player visible(Player p, String nom) {
        Player v = Bukkit.getPlayerExact(nom);
        if (v == null) {
            v = Bukkit.getPlayer(nom);
        }
        return v == null || (!v.equals(p) && !p.canSee(v)) ? null : v;
    }

    private void refus(Player p, String cle, String... remplacements) {
        plugin.envoi().refuser(p, cle, remplacements);
    }
}
