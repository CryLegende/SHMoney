package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Les fenêtres du menu (dialogues) : envoyer de l'argent et en demander. Le joueur est déjà choisi (tête du menu, « /pay
 * Pseudo ») ou s'écrit, puis le montant et un petit mot. Tout est vérifié à la validation, une erreur rouvre la fenêtre avec ce
 * qui était écrit ; la commande est ensuite lancée au nom du joueur.
 */
final class Fenetres {

    /** Ce qui change entre un envoi et une demande : le début des textes, et ce qui est vérifié. */
    private enum Genre {
        ENVOI("envoi"),
        DEMANDE("demande");

        final String textes;

        Genre(String textes) {
            this.textes = textes;
        }
    }

    /** Ce que le joueur a écrit. « choisi » : le pseudo ne s'écrit pas, il vient du menu ou de la commande. */
    private record Ecrit(String joueur, boolean choisi, String montant, String mot) {
    }

    private final SHMoney plugin;

    Fenetres(SHMoney plugin) {
        this.plugin = plugin;
    }

    /** Envoyer de l'argent à ce joueur, ou à celui dont le pseudo sera écrit (null). */
    void envoyer(Player p, String joueur) {
        ouvrir(p, Genre.ENVOI, new Ecrit(joueur == null ? "" : joueur, joueur != null, "", ""), null);
    }

    /** Demander de l'argent à ce joueur, ou à celui dont le pseudo sera écrit (null). */
    void demander(Player p, String joueur) {
        ouvrir(p, Genre.DEMANDE, new Ecrit(joueur == null ? "" : joueur, joueur != null, "", ""), null);
    }

    private void ouvrir(Player p, Genre g, Ecrit x, String erreur) {
        Textes t = plugin.textes();
        p.closeInventory();
        String commande = g == Genre.ENVOI ? plugin.reglages().commandeMenu : "money " + ServiceDemandes.DEMANDER;
        if (!plugin.dialogues().possible(p)) {
            // client trop ancien : la commande à compléter dans la barre de chat
            String debut = "/" + commande + " " + (x.choisi() ? x.joueur() + " " : "");
            p.sendMessage(t.chat(t.texte(g.textes + (x.choisi() ? ".sans-dialogue-joueur" : ".sans-dialogue"), "joueur", x.joueur()))
                    .clickEvent(ClickEvent.suggestCommand(debut)));
            return;
        }
        List<Dialogues.Champ> champs = new ArrayList<>();
        if (!x.choisi()) {
            champs.add(new Dialogues.Champ("joueur", t.texte("envoi.dialogue.champ-joueur"), x.joueur(), 16));
        }
        champs.add(new Dialogues.Champ("montant", t.texte("envoi.dialogue.champ-montant"), x.montant(), 24));
        int longueur = plugin.reglages().motLongueur;
        if (longueur > 0) {
            champs.add(new Dialogues.Champ("mot", t.texte("envoi.dialogue.champ-mot"), x.mot(), longueur));
        }
        List<String> lignes = new ArrayList<>();
        for (String l : t.lignes(g.textes + (x.choisi() ? ".dialogue-montant.lignes" : ".dialogue.lignes"))) {
            lignes.add(Textes.remplacer(l, "joueur", x.joueur()));
        }
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes, erreur, champs, t.texte(g.textes + ".dialogue.valider"),
                t.texte(g.textes + ".dialogue.annuler"));
        plugin.dialogues().montrer(p, g.textes, ecran, (q, valide, v) -> {
            if (!valide) {
                plugin.dialogues().fermer(q);
                return;
            }
            verifier(q, g, new Ecrit(x.choisi() ? x.joueur() : v.getOrDefault("joueur", "").trim(), x.choisi(),
                    v.getOrDefault("montant", "").trim(), Saisie.mot(v.getOrDefault("mot", ""))));
        });
    }

    /** Vérifie le joueur et le montant ; en cas d'erreur, la même fenêtre revient avec l'erreur. Sinon la commande part. */
    private void verifier(Player p, Genre g, Ecrit x) {
        Reglages r = plugin.reglages();
        if (x.joueur().isEmpty()) {
            erreur(p, g, x, "envoi.erreur-joueur");
            return;
        }
        Player enLigne = Bukkit.getPlayerExact(x.joueur());
        if (g == Genre.DEMANDE && (enLigne == null || !p.canSee(enLigne))) {
            erreur(p, g, x, "demande.erreur-absent");
            return;
        }
        OfflinePlayer cible = enLigne != null ? enLigne : Bukkit.getOfflinePlayerIfCached(x.joueur());
        if (cible == null || cible.getName() == null || (!cible.isOnline() && !cible.hasPlayedBefore())) {
            erreur(p, g, x, "envoi.erreur-inconnu");
            return;
        }
        if (cible.getUniqueId().equals(p.getUniqueId())) {
            erreur(p, g, x, g.textes + ".erreur-soi-meme");
            return;
        }
        BigDecimal montant = Montants.lire(x.montant());
        if (montant == null || montant.compareTo(r.maximum) > 0) {
            erreur(p, g, x, montant == null ? "envoi.erreur-montant" : "envoi.erreur-maximum");
            return;
        }
        String suite = cible.getName() + " " + Montants.brut(montant) + (x.mot().isEmpty() ? "" : " " + x.mot());
        if (g == Genre.DEMANDE) {
            plugin.dialogues().fermer(p);
            plugin.envoi().taper(p, "money " + ServiceDemandes.DEMANDER + " " + suite);
            return;
        }
        if (plugin.economie() != null && plugin.economie().getBalance(p) < montant.doubleValue()) {
            erreur(p, g, x, "envoi.erreur-fonds");
            return;
        }
        String commande = r.commandeMenu + " " + suite;
        if (!plugin.envoi().aConfirmer(montant)) {
            plugin.dialogues().fermer(p);
            plugin.envoi().taper(p, commande);
            return;
        }
        Textes t = plugin.textes();
        List<String> lignes = new ArrayList<>();
        for (String l : t.lignes("envoi.confirmation.lignes")) {
            lignes.add(Textes.remplacer(l, "montant", Montants.nombre(montant.doubleValue()), "joueur", cible.getName()));
        }
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes, null, List.of(), t.texte("envoi.confirmation.valider"),
                t.texte("envoi.confirmation.annuler"));
        plugin.dialogues().montrer(p, "confirmer", ecran, (q, ok, v) -> {
            plugin.dialogues().fermer(q);
            if (ok) {
                plugin.envoi().taper(q, commande + " " + r.motConfirmer);
            }
        });
    }

    private void erreur(Player p, Genre g, Ecrit x, String cle) {
        plugin.reglages().sonErreur.jouer(p);
        ouvrir(p, g, x, plugin.textes().texte(cle, "joueur", x.joueur(),
                "max", Montants.nombre(plugin.reglages().maximum.doubleValue())));
    }
}
