package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.Cry_Legende.sHMoney.api.MotEnvoyeEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * L'envoi d'argent. Un /pay tapé avec « 50k », « 1,5M » ou « 50.000.000 » part avec le montant en chiffres, même écrit avant
 * le pseudo ; au-dessus du seuil, il attend une confirmation (clic dans le chat, ou la même commande avec « confirmer » à la
 * fin). « /pay Pseudo » seul ouvre la fenêtre du montant. Dans tous les cas c'est le /pay d'EssentialsX qui fait le virement,
 * avec ses règles et ses messages.
 *
 * <p>Un petit mot peut suivre le montant. EssentialsX ne le connaît pas : la commande est retenue, le mot vérifié (longueur,
 * joueur muet), puis le /pay repart sans lui et le mot rejoint le virement s'il a bien lieu. La commande passe par ici après
 * les plugins qui lisent les commandes en priorité LOW (filtre de texte, joueurs ignorés) : le mot est déjà filtré.</p>
 */
final class Envoi implements Listener {

    /** Le petit mot du /pay en train d'être lancé par ce joueur, le temps de la commande. */
    private record EnCours(UUID payeur, BigDecimal montant, String mot) {
    }

    private final SHMoney plugin;
    // le temps d'une commande, sur le fil qui la lance : deux mondes en lancent en même temps
    private final ThreadLocal<EnCours> enCours = new ThreadLocal<>();
    private final ThreadLocal<UUID> fenetre = new ThreadLocal<>();

    Envoi(SHMoney plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void commande(PlayerCommandPreprocessEvent e) {
        String message = e.getMessage();
        if (message.length() < 2 || message.charAt(0) != '/') {
            return;
        }
        String[] mots = message.substring(1).trim().split("\\s+");
        if (mots.length < 2) {
            return;
        }
        String label = mots[0].toLowerCase(Locale.ROOT);
        String nu = label.startsWith("essentials:") ? label.substring("essentials:".length()) : label;
        Reglages r = plugin.reglages();
        if (!r.commandesEnvoi.contains(nu) || mots[1].startsWith("*")) {
            return;
        }
        mots = Saisie.pseudoDAbord(mots);
        String cible = mots[1];
        Player p = e.getPlayer();
        if (mots.length == 2) {
            OfflinePlayer vise = Commandes.trouver(p, cible);
            if (vise != null && !vise.getUniqueId().equals(p.getUniqueId()) && p.hasPermission("shmoney.use")) {
                e.setCancelled(true);
                plugin.fenetres().envoyer(p, vise.getName());
            }
            return;
        }
        Saisie s = lire(p, mots, 2);
        if (s.etat() != Saisie.Etat.OK) {
            // rien ne passe à EssentialsX : « 3b » y vaut 3 milliards, payés sans confirmation
            e.setCancelled(true);
            refuser(p, s, "envoi.montant-illisible");
            return;
        }
        String mot = r.motLongueur == 0 ? "" : Saisie.mot(s.mot());
        if (!mot.isEmpty()) {
            e.setCancelled(true);
            avecMot(p, mots[0], cible, s, mot);
            return;
        }
        String commande = mots[0] + " " + cible + " " + Montants.brut(s.montant());
        if (!s.confirme() && aConfirmer(s.montant())) {
            e.setCancelled(true);
            demanderConfirmation(p, mots[0], cible, s.montant(), "");
            return;
        }
        if (!message.equals("/" + commande)) {
            e.setMessage("/" + commande);
        }
    }

    /**
     * Le montant et le petit mot d'une commande de ce joueur. Une commande lancée par une fenêtre a son montant et son mot dans
     * deux champs séparés : ils ne se mélangent pas.
     */
    Saisie lire(Player p, String[] mots, int debut) {
        Reglages r = plugin.reglages();
        return p.getUniqueId().equals(fenetre.get())
                ? Saisie.exacte(mots, debut, r.motConfirmer, r.maximum)
                : Saisie.lire(mots, debut, r.motConfirmer, r.maximum);
    }

    /** Tape une commande à la place du joueur depuis une fenêtre : elle passe par les mêmes filtres que s'il l'avait écrite. */
    void taper(Player p, String commande) {
        fenetre.set(p.getUniqueId());
        try {
            p.chat("/" + commande);
        } finally {
            fenetre.remove();
        }
    }

    private void avecMot(Player p, String label, String cible, Saisie s, String mot) {
        if (!motPossible(p, mot)) {
            return;
        }
        plugin.muets().demander(p, muet -> {
            if (muet) {
                refuser(p, "mot.muet");
            } else if (!s.confirme() && aConfirmer(s.montant())) {
                demanderConfirmation(p, label, cible, s.montant(), mot);
            } else {
                payer(p, label, cible, s.montant(), mot);
            }
        });
    }

    /** Vrai si le mot n'est pas trop long ; sinon le joueur sait que rien n'est parti. */
    boolean motPossible(Player p, String mot) {
        int max = plugin.reglages().motLongueur;
        if (mot.length() <= max) {
            return true;
        }
        refuser(p, "mot.trop-long", "max", String.valueOf(max));
        return false;
    }

    /** Lance le /pay, déjà confirmé ; le petit mot attend que le virement ait lieu, le temps de la commande. */
    private void payer(Player p, String label, String cible, BigDecimal montant, String mot) {
        enCours.set(new EnCours(p.getUniqueId(), montant, mot));
        try {
            p.chat("/" + label + " " + cible + " " + Montants.brut(montant)
                    + (aConfirmer(montant) ? " " + plugin.reglages().motConfirmer : ""));
        } finally {
            enCours.remove();
        }
    }

    /** Un virement vient d'avoir lieu : son petit mot rejoint les deux lignes du journal et s'affiche des deux côtés. */
    void vire(Player payeur, UUID recu, String nomRecu, BigDecimal montant, Journal.Mouvement sortie, Journal.Mouvement entree) {
        EnCours x = enCours.get();
        if (x == null || x.mot().isEmpty() || !x.payeur().equals(payeur.getUniqueId()) || x.montant().compareTo(montant) != 0) {
            return;
        }
        enCours.remove();
        if (sortie != null) {
            sortie.mot = x.mot();
        }
        plugin.textes().envoyerMot(payeur, "mot.ligne", x.mot());
        // un joueur qui ignore celui qui paie reçoit l'argent sans le mot ; celui qui paie n'en sait rien
        if (plugin.ignore(recu, payeur)) {
            return;
        }
        if (entree != null) {
            entree.mot = x.mot();
        }
        Player q = Bukkit.getPlayer(recu);
        if (q != null) {
            plugin.textes().envoyerMot(q, "mot.ligne", x.mot());
        }
        Bukkit.getPluginManager().callEvent(new MotEnvoyeEvent(payeur, nomRecu, x.mot()));
    }

    boolean aConfirmer(BigDecimal montant) {
        BigDecimal seuil = plugin.reglages().seuilConfirmation;
        return seuil.signum() > 0 && montant.compareTo(seuil) >= 0;
    }

    /**
     * Message de chat avec un bouton Confirmer (valable une fois, quelques secondes) qui lance le /pay. Un début de pseudo y
     * prend le pseudo entier : le joueur lit à qui il envoie, et le clic paie celui-là, même si un autre s'est connecté.
     */
    private void demanderConfirmation(Player p, String label, String tape, BigDecimal montant, String mot) {
        Textes t = plugin.textes();
        Reglages r = plugin.reglages();
        OfflinePlayer vise = Commandes.trouver(p, tape);
        String cible = destinataire(tape, vise == null ? null : vise.getName(), plugin.economie()::hasAccount);
        Component bouton = t.chat(t.texte("envoi.bouton-confirmer"))
                .clickEvent(ClickEvent.callback(a -> {
                    if (a instanceof Player q && q.getUniqueId().equals(p.getUniqueId()) && q.isOnline()) {
                        payer(q, label, cible, montant, mot);
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(r.confirmationSecondes)).build()));
        Component texte = t.chat(t.texte("envoi.confirmer", "montant", Montants.nombre(montant.doubleValue()), "joueur", cible));
        String commande = "/" + label + " " + cible + " " + Montants.brut(montant) + (mot.isEmpty() ? "" : " " + mot) + " " + r.motConfirmer;
        p.sendMessage(Textes.poser(texte, "commande", commande).append(Component.space()).append(bouton));
        r.sonClic.jouer(p);
    }

    /**
     * Le pseudo que le /pay confirmé paiera. Un début de pseudo devient le pseudo entier trouvé ; un pseudo qu'EssentialsX connaît
     * reste lui-même : le serveur oublie un joueur absent depuis longtemps, et « Max » deviendrait « Maxime », qui est connecté.
     */
    static String destinataire(String tape, String trouve, Predicate<String> connu) {
        return trouve == null || !trouve.equalsIgnoreCase(tape) && connu.test(tape) ? tape : trouve;
    }

    /** Dit pourquoi ce montant ne va pas ; « illisible » : la clé du message quand il ne se lit pas. */
    void refuser(Player p, Saisie s, String illisible) {
        switch (s.etat()) {
            case AMBIGU -> refuser(p, "mot.montant-ambigu");
            case TROP_HAUT -> refuser(p, "envoi.montant-trop-haut", "max", Montants.nombre(plugin.reglages().maximum.doubleValue()));
            default -> refuser(p, illisible);
        }
    }

    void refuser(Player p, String cle, String... remplacements) {
        plugin.reglages().sonErreur.jouer(p);
        plugin.textes().envoyer(p, cle, remplacements);
    }
}
