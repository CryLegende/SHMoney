package org.Cry_Legende.sHMoney;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.ViaSupport;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Saisies par dialogue natif (clients 1.21.6 et plus ; Geyser les montre en formulaire) : des champs de texte ou une simple
 * confirmation, avec Valider et Annuler. Chaque dialogue affiché reçoit un jeton aléatoire glissé dans la clé de ses
 * boutons (<code>shmoney:&lt;saisie&gt;/&lt;jeton&gt;/&lt;action&gt;</code>) et un seul dialogue est attendu par joueur : un
 * clic n'est pris qu'une fois, avant l'expiration, s'il correspond. L'action revérifie ensuite tout (joueur, montant).
 */
final class Dialogues implements Listener {

    static final String NAMESPACE = "shmoney";
    private static final String VALIDER = "valider";
    private static final String ANNULER = "annuler";
    private static final int LARGEUR = 300;
    private static final SecureRandom HASARD = new SecureRandom();

    /** Réponse du joueur, sur le fil principal ; valeurs vides si Annuler. */
    interface Reponse {
        void accepter(Player joueur, boolean valide, Map<String, String> valeurs);
    }

    record Champ(String id, String libelle, String initial, int max) {
    }

    /** Contenu : lignes (la première est le titre), erreur en tête (null : aucune), champs, boutons. */
    record Ecran(List<String> lignes, String erreur, List<Champ> champs, String oui, String non) {
    }

    private record Attente(String saisie, String jeton, long expire, List<String> champs, Reponse reponse) {
    }

    private final SHMoney plugin;
    private final DialogBlindness aveuglement;
    private final Map<UUID, Attente> attentes = new ConcurrentHashMap<>();

    Dialogues(SHMoney plugin, DialogBlindness aveuglement) {
        this.plugin = plugin;
        this.aveuglement = aveuglement;
    }

    /** Dialogues activés et client assez récent (sans ViaVersion, tous les clients ont la version du serveur). */
    boolean possible(Player p) {
        Reglages r = plugin.reglages();
        if (!r.dialoguesActifs) {
            return false;
        }
        try {
            return !plugin.getServer().getPluginManager().isPluginEnabled("ViaVersion") || ViaSupport.protocol(p) >= r.protocoleMin;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Affiche le dialogue au tick suivant (le temps qu'un menu ouvert se ferme). Faux s'il n'a pas pu être préparé. */
    boolean montrer(Player p, String saisie, Ecran ecran, Reponse reponse) {
        byte[] octets = new byte[16];
        HASARD.nextBytes(octets);
        List<String> champs = new ArrayList<>();
        for (Champ c : ecran.champs()) {
            champs.add(c.id());
        }
        Attente a = new Attente(saisie, HexFormat.of().formatHex(octets), System.nanoTime() + 600_000_000_000L, champs, reponse);
        Dialog d;
        try {
            d = construire(a, ecran);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Dialogue « " + saisie + " » impossible pour " + p.getName() + " : " + e, e);
            return false;
        }
        attentes.put(p.getUniqueId(), a);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (attentes.get(p.getUniqueId()) != a || !SHMoney.present(p)) {
                return;
            }
            try {
                aveuglement.show(p, d);
            } catch (RuntimeException e) {
                attentes.remove(p.getUniqueId(), a);
                plugin.getLogger().log(Level.WARNING, "Affichage du dialogue « " + saisie + " » impossible pour " + p.getName() + " : " + e, e);
            }
        });
        return true;
    }

    private static Dialog construire(Attente a, Ecran e) {
        List<DialogBody> corps = new ArrayList<>();
        for (int i = 0; i < e.lignes().size(); i++) {
            corps.add(DialogBody.plainMessage(Textes.LEGACY.deserialize(e.lignes().get(i)), LARGEUR));
            if (i == 1 && e.erreur() != null && !e.erreur().isEmpty()) {
                corps.add(DialogBody.plainMessage(Textes.LEGACY.deserialize(e.erreur()), LARGEUR));
            }
        }
        if (e.lignes().size() < 2 && e.erreur() != null && !e.erreur().isEmpty()) {
            corps.add(DialogBody.plainMessage(Textes.LEGACY.deserialize(e.erreur()), LARGEUR));
        }
        List<DialogInput> champs = new ArrayList<>();
        for (Champ c : e.champs()) {
            int max = Math.max(1, c.max());
            TextDialogInput.Builder b = DialogInput.text(c.id(), Textes.LEGACY.deserialize(c.libelle())).width(LARGEUR).maxLength(max);
            if (c.initial() != null && !c.initial().isEmpty()) {
                // le client refuse (et déconnecte) un texte initial plus long que la limite
                b.initial(c.initial().length() > max ? c.initial().substring(0, max) : c.initial());
            }
            champs.add(b.build());
        }
        // titre vide : l'icône d'avertissement du client reste seule sur sa ligne, le titre est la première ligne du corps
        DialogBase base = DialogBlindness.stayOpen(DialogBase.builder(Component.empty()))
                .canCloseWithEscape(true)
                .body(corps)
                .inputs(champs)
                .build();
        ActionButton oui = ActionButton.builder(Textes.LEGACY.deserialize(e.oui()))
                .action(DialogAction.customClick(cle(a.saisie(), a.jeton(), VALIDER), null)).build();
        ActionButton non = ActionButton.builder(Textes.LEGACY.deserialize(e.non()))
                .action(DialogAction.customClick(cle(a.saisie(), a.jeton(), ANNULER), null)).build();
        return Dialog.create(f -> f.empty().base(base).type(DialogType.confirmation(oui, non)));
    }

    private static Key cle(String saisie, String jeton, String action) {
        return Key.key(NAMESPACE, saisie + "/" + jeton + "/" + action);
    }

    @EventHandler
    public void depart(PlayerQuitEvent e) {
        attentes.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void clic(PlayerCustomClickEvent e) {
        Key id = e.getIdentifier();
        if (!NAMESPACE.equals(id.namespace()) || !(e.getCommonConnection() instanceof PlayerGameConnection jeu)) {
            return;
        }
        Player p = jeu.getPlayer();
        String[] parts = id.value().split("/", -1);
        if (parts.length != 3 || parts[1].length() != 32 || !(VALIDER.equals(parts[2]) || ANNULER.equals(parts[2]))) {
            return;
        }
        Attente a = attentes.get(p.getUniqueId());
        if (a == null || !a.saisie().equals(parts[0])
                || !MessageDigest.isEqual(a.jeton().getBytes(StandardCharsets.UTF_8), parts[1].getBytes(StandardCharsets.UTF_8))
                || !attentes.remove(p.getUniqueId(), a)) {
            return;
        }
        boolean valide = VALIDER.equals(parts[2]);
        Map<String, String> valeurs = new HashMap<>();
        if (valide) {
            try {
                DialogResponseView v = e.getDialogResponseView();
                for (String c : a.champs()) {
                    String t = v == null ? null : v.getText(c);
                    valeurs.put(c, t == null ? "" : t);
                }
            } catch (RuntimeException ignored) {
                // réponse illisible : champs vides
            }
        }
        boolean expire = System.nanoTime() - a.expire() >= 0;
        Runnable suite = () -> {
            if (!SHMoney.present(p)) {
                return;
            }
            if (expire) {
                aveuglement.close(p);
                plugin.textes().envoyer(p, "dialogue.expire");
                return;
            }
            try {
                a.reponse().accepter(p, valide, valeurs);
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.WARNING, "Dialogue « " + parts[0] + " » de " + p.getName() + " : " + ex, ex);
            }
        };
        if (plugin.getServer().isPrimaryThread()) {
            suite.run();
        } else {
            plugin.getServer().getScheduler().runTask(plugin, suite);
        }
    }

    /** Ferme le dialogue affiché (s'il y en a un) et rend la vue. */
    void fermer(Player p) {
        aveuglement.close(p);
    }

    void vider() {
        attentes.clear();
    }
}
