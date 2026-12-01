package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * L'envoi d'argent. Un /pay tapé avec « 50k », « 1,5M » ou « 50.000.000 » part avec le montant en chiffres ; au-dessus du
 * seuil, il attend une confirmation (clic dans le chat, ou la même commande avec « confirmer » à la fin). Le bouton du menu
 * ouvre un dialogue (pseudo et montant). Dans tous les cas c'est le /pay d'EssentialsX qui fait le virement, avec ses
 * règles et ses messages.
 */
final class Envoi implements Listener {

    private final SHMoney plugin;

    Envoi(SHMoney plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void commande(PlayerCommandPreprocessEvent e) {
        String message = e.getMessage();
        if (message.length() < 2 || message.charAt(0) != '/') {
            return;
        }
        String[] mots = message.substring(1).trim().split("\\s+");
        if (mots.length < 3) {
            return;
        }
        String label = mots[0].toLowerCase(Locale.ROOT);
        String nu = label.startsWith("essentials:") ? label.substring("essentials:".length()) : label;
        Reglages r = plugin.reglages();
        if (!r.commandesEnvoi.contains(nu)) {
            return;
        }
        String cible = mots[1];
        if (cible.startsWith("*")) {
            return;
        }
        int fin = mots.length;
        boolean confirme = mots[fin - 1].toLowerCase(Locale.ROOT).equals(r.motConfirmer);
        if (confirme) {
            fin--;
        }
        if (fin < 3) {
            return;
        }
        BigDecimal montant = Montants.lire(String.join("", Arrays.copyOfRange(mots, 2, fin)), r.maximum);
        if (montant == null) {
            // illisible : EssentialsX répond lui-même
            return;
        }
        String commande = mots[0] + " " + cible + " " + Montants.brut(montant);
        if (!confirme && aConfirmer(montant)) {
            e.setCancelled(true);
            demanderConfirmation(e.getPlayer(), cible, montant, commande);
            return;
        }
        if (!message.equals("/" + commande)) {
            e.setMessage("/" + commande);
        }
    }

    private boolean aConfirmer(BigDecimal montant) {
        BigDecimal seuil = plugin.reglages().seuilConfirmation;
        return seuil.signum() > 0 && montant.compareTo(seuil) >= 0;
    }

    /** Message de chat avec un bouton Confirmer (valable une fois, quelques secondes) qui lance le /pay. */
    private void demanderConfirmation(Player p, String cible, BigDecimal montant, String commande) {
        Textes t = plugin.textes();
        Reglages r = plugin.reglages();
        Component bouton = t.chat(t.texte("envoi.bouton-confirmer"))
                .clickEvent(ClickEvent.callback(a -> {
                    if (a instanceof Player q && q.getUniqueId().equals(p.getUniqueId()) && q.isOnline()) {
                        q.performCommand(commande);
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(r.confirmationSecondes)).build()));
        p.sendMessage(t.chat(t.texte("envoi.confirmer", "montant", Montants.nombre(montant.doubleValue()), "joueur", cible,
                "commande", "/" + commande + " " + r.motConfirmer)).append(Component.space()).append(bouton));
        r.sonClic.jouer(p);
    }

    /** Bouton du menu : dialogue pseudo + montant, ou la commande à taper pour un client sans dialogue. */
    void ouvrir(Player p, String erreur, String joueur, String montant) {
        Textes t = plugin.textes();
        if (!plugin.dialogues().possible(p)) {
            p.closeInventory();
            p.sendMessage(t.chat(t.texte("envoi.sans-dialogue")).clickEvent(ClickEvent.suggestCommand("/" + plugin.reglages().commandeMenu + " ")));
            return;
        }
        p.closeInventory();
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes("envoi.dialogue.lignes"), erreur,
                List.of(new Dialogues.Champ("joueur", t.texte("envoi.dialogue.champ-joueur"), joueur, 16),
                        new Dialogues.Champ("montant", t.texte("envoi.dialogue.champ-montant"), montant, 24)),
                t.texte("envoi.dialogue.valider"), t.texte("envoi.dialogue.annuler"));
        plugin.dialogues().montrer(p, "envoyer", ecran, this::reponse);
    }

    /** Joueur choisi dans le menu : dialogue du montant seul, ou la commande à compléter pour un client sans dialogue. */
    void ouvrirMontant(Player p, String nom, String erreur, String montant) {
        Textes t = plugin.textes();
        if (!plugin.dialogues().possible(p)) {
            p.closeInventory();
            p.sendMessage(t.chat(t.texte("envoi.sans-dialogue-joueur", "joueur", nom)).clickEvent(ClickEvent.suggestCommand("/" + plugin.reglages().commandeMenu + " " + nom + " ")));
            return;
        }
        p.closeInventory();
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes("envoi.dialogue-montant.lignes", "joueur", nom), erreur,
                List.of(new Dialogues.Champ("montant", t.texte("envoi.dialogue.champ-montant"), montant, 24)),
                t.texte("envoi.dialogue.valider"), t.texte("envoi.dialogue.annuler"));
        plugin.dialogues().montrer(p, "montant", ecran, (q, valide, v) -> {
            if (!valide) {
                plugin.dialogues().fermer(q);
                return;
            }
            verifier(q, nom, v.getOrDefault("montant", "").trim(), true);
        });
    }

    private void reponse(Player p, boolean valide, Map<String, String> v) {
        if (!valide) {
            plugin.dialogues().fermer(p);
            return;
        }
        verifier(p, v.getOrDefault("joueur", "").trim(), v.getOrDefault("montant", "").trim(), false);
    }

    /** Vérifie le joueur et le montant ; en cas d'erreur, le même dialogue revient avec l'erreur. Sinon /pay (confirmé au-dessus du seuil). */
    private void verifier(Player p, String nom, String texteMontant, boolean joueurChoisi) {
        Textes t = plugin.textes();
        Reglages r = plugin.reglages();
        if (nom.isEmpty()) {
            erreur(p, "envoi.erreur-joueur", nom, texteMontant, joueurChoisi);
            return;
        }
        Player enLigne = Bukkit.getPlayerExact(nom);
        OfflinePlayer cible = enLigne != null ? enLigne : Bukkit.getOfflinePlayerIfCached(nom);
        if (cible == null || cible.getName() == null || (!cible.isOnline() && !cible.hasPlayedBefore())) {
            erreur(p, "envoi.erreur-inconnu", nom, texteMontant, joueurChoisi);
            return;
        }
        if (cible.getUniqueId().equals(p.getUniqueId())) {
            erreur(p, "envoi.erreur-soi-meme", nom, texteMontant, joueurChoisi);
            return;
        }
        BigDecimal montant = Montants.lire(texteMontant, r.maximum);
        if (montant == null) {
            erreur(p, "envoi.erreur-montant", nom, texteMontant, joueurChoisi);
            return;
        }
        if (plugin.economie() != null && plugin.economie().getBalance(p) < montant.doubleValue()) {
            erreur(p, "envoi.erreur-fonds", nom, texteMontant, joueurChoisi);
            return;
        }
        String commande = r.commandeMenu + " " + cible.getName() + " " + Montants.brut(montant);
        if (!aConfirmer(montant)) {
            plugin.dialogues().fermer(p);
            p.performCommand(commande);
            return;
        }
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes("envoi.confirmation.lignes", "montant", Montants.nombre(montant.doubleValue()),
                "joueur", cible.getName()), null, List.of(), t.texte("envoi.confirmation.valider"), t.texte("envoi.confirmation.annuler"));
        plugin.dialogues().montrer(p, "confirmer", ecran, (q, ok, x) -> {
            plugin.dialogues().fermer(q);
            if (ok) {
                q.performCommand(commande);
            }
        });
    }

    /** Bouton Chèque du menu : dialogue du montant, puis le /cheque de SHWithdraw (« tout » = tout son argent). */
    void ouvrirCheque(Player p, String erreur, String montant) {
        Textes t = plugin.textes();
        if (!plugin.dialogues().possible(p)) {
            p.closeInventory();
            p.sendMessage(t.chat(t.texte("cheque.sans-dialogue")).clickEvent(ClickEvent.suggestCommand("/" + t.texte("cheque.commande") + " ")));
            return;
        }
        p.closeInventory();
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes("cheque.dialogue.lignes"), erreur,
                List.of(new Dialogues.Champ("montant", t.texte("cheque.dialogue.champ-montant"), montant, 24)),
                t.texte("cheque.dialogue.valider"), t.texte("cheque.dialogue.annuler"));
        plugin.dialogues().montrer(p, "cheque", ecran, (q, valide, v) -> {
            if (!valide) {
                plugin.dialogues().fermer(q);
                return;
            }
            String texte = v.getOrDefault("montant", "").trim();
            String commande = t.texte("cheque.commande");
            if (texte.equalsIgnoreCase(t.texte("cheque.mot-tout")) || texte.equalsIgnoreCase("all")) {
                plugin.dialogues().fermer(q);
                q.performCommand(commande + " all");
                return;
            }
            BigDecimal m = Montants.lire(texte, plugin.reglages().maximum);
            if (m == null) {
                plugin.reglages().sonErreur.jouer(q);
                ouvrirCheque(q, t.texte("cheque.erreur-montant"), texte);
                return;
            }
            plugin.dialogues().fermer(q);
            q.performCommand(commande + " " + Montants.brut(m));
        });
    }

    private void erreur(Player p, String cle, String nom, String montant, boolean joueurChoisi) {
        plugin.reglages().sonErreur.jouer(p);
        String texte = plugin.textes().texte(cle, "joueur", nom);
        if (joueurChoisi) {
            ouvrirMontant(p, nom, texte, montant);
        } else {
            ouvrir(p, texte, nom, montant);
        }
    }

    private List<String> lignes(String cle, String... remplacements) {
        List<String> out = new java.util.ArrayList<>();
        for (String l : plugin.textes().lignes(cle)) {
            out.add(Textes.remplacer(l, remplacements));
        }
        return out;
    }
}
