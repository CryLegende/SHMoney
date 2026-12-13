package org.Cry_Legende.sHMoney;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * /money et /bal : sans argument le menu, avec un pseudo l'argent de ce joueur. /shmoney : administration.
 */
final class Commandes implements CommandExecutor, TabCompleter {

    private static final List<String> ADMIN = List.of("reload", "journal", "bilan", "statut");

    private final SHMoney plugin;

    Commandes(SHMoney plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, String @NotNull [] args) {
        if (cmd.getName().equalsIgnoreCase("shmoney")) {
            admin(sender, args);
            return true;
        }
        Textes t = plugin.textes();
        if (args.length == 0) {
            if (!(sender instanceof Player p)) {
                t.envoyer(sender, "commande.usage-console", "commande", label);
                return true;
            }
            if (!p.hasPermission("shmoney.use")) {
                t.envoyer(p, "commande.permission");
                return true;
            }
            plugin.menus().ouvrir(p, Menus.ACCUEIL, 0, 0);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase(plugin.reglages().banqueMotMoney) && sender instanceof Player p) {
            if (!p.hasPermission("shmoney.use")) {
                t.envoyer(p, "commande.permission");
                return true;
            }
            plugin.menus().ouvrir(p, Menus.BANQUE, 0, 0);
            return true;
        }
        if (!sender.hasPermission("shmoney.autres")) {
            t.envoyer(sender, "commande.permission");
            return true;
        }
        OfflinePlayer cible = trouver(args[0]);
        if (cible == null) {
            t.envoyer(sender, "solde.inconnu", "joueur", args[0]);
            return true;
        }
        double solde = plugin.economie() == null ? 0 : plugin.economie().getBalance(cible);
        t.envoyer(sender, "solde.autre", "joueur", cible.getName(), "montant", Montants.nombre(solde));
        return true;
    }

    /** Joueur connecté (début du pseudo accepté) ou déjà venu, ou null. */
    static OfflinePlayer trouver(String nom) {
        Player enLigne = Bukkit.getPlayerExact(nom);
        if (enLigne == null) {
            enLigne = Bukkit.getPlayer(nom);
        }
        if (enLigne != null) {
            return enLigne;
        }
        OfflinePlayer o = Bukkit.getOfflinePlayerIfCached(nom);
        return o != null && o.getName() != null && o.hasPlayedBefore() ? o : null;
    }

    private void admin(CommandSender s, String[] args) {
        Textes t = plugin.textes();
        String sous = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!ADMIN.contains(sous) || !s.hasPermission("shmoney.admin." + sous)) {
            List<String> permises = new ArrayList<>();
            for (String a : ADMIN) {
                if (s.hasPermission("shmoney.admin." + a)) {
                    permises.add(a);
                }
            }
            t.envoyer(s, permises.isEmpty() ? "commande.permission" : "admin.usage", "sous", String.join("|", permises));
            return;
        }
        switch (sous) {
            case "reload" -> plugin.recharger(s);
            case "journal" -> journal(s, args);
            case "bilan" -> bilan(s, args);
            default -> statut(s);
        }
    }

    private void journal(CommandSender s, String[] args) {
        Textes t = plugin.textes();
        if (args.length < 2) {
            t.envoyer(s, "admin.usage-journal");
            return;
        }
        OfflinePlayer cible = trouver(args[1]);
        if (cible == null) {
            t.envoyer(s, "solde.inconnu", "joueur", args[1]);
            return;
        }
        int nombre = args.length > 2 ? entier(args[2], 15) : 15;
        plugin.journal().instantane(cible.getUniqueId(), 0, 0, Math.max(1, Math.min(100, nombre))).whenComplete((i, e) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (e != null || i == null) {
                        t.envoyer(s, "admin.erreur-base");
                        return;
                    }
                    Sources sources = plugin.sources();
                    t.envoyer(s, "admin.journal-titre", "joueur", cible.getName(), "nombre", String.valueOf(i.lignes().size()));
                    for (int k = i.lignes().size() - 1; k >= 0; k--) {
                        Base.LigneLue l = i.lignes().get(k);
                        t.envoyer(s, l.montant() > 0 ? "admin.journal-entree" : "admin.journal-sortie",
                                "quand", t.quand(l.fin(), plugin.reglages().fuseau),
                                "montant", Montants.nombre(Math.abs(l.montant())),
                                "source", sources.get(l.source()).nom(),
                                "detail", l.detail().isEmpty() ? "" : t.texte("admin.journal-detail", "detail", l.detail()),
                                "nombre", l.nombre() > 1 ? t.texte("admin.journal-nombre", "nombre", String.valueOf(l.nombre())) : "",
                                "solde", Montants.nombre(l.solde()));
                    }
                    for (Map.Entry<String, Base.Totaux> e2 : i.totaux().entrySet()) {
                        Base.Totaux x = e2.getValue();
                        if (x.gains[2] < 0.01 && x.depenses[2] < 0.01) {
                            continue;
                        }
                        t.envoyer(s, "admin.journal-total", "source", sources.get(e2.getKey()).nom(),
                                "entrees", Montants.nombre(x.gains[2]), "sorties", Montants.nombre(x.depenses[2]));
                    }
                }));
    }

    private void bilan(CommandSender s, String[] args) {
        Textes t = plugin.textes();
        int jours = args.length > 1 ? Math.max(1, Math.min(365, entier(args[1], 7))) : 7;
        plugin.journal().bilan(jours).whenComplete((b, e) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (e != null || b == null) {
                t.envoyer(s, "admin.erreur-base");
                return;
            }
            Sources sources = plugin.sources();
            List<Map.Entry<String, double[]>> liste = new ArrayList<>(b.entrySet());
            liste.sort((x, y) -> Double.compare(y.getValue()[0] - y.getValue()[1], x.getValue()[0] - x.getValue()[1]));
            double entrees = 0;
            double sorties = 0;
            t.envoyer(s, "admin.bilan-titre", "jours", String.valueOf(jours));
            for (Map.Entry<String, double[]> x : liste) {
                double[] v = x.getValue();
                entrees += v[0];
                sorties += v[1];
                t.envoyer(s, "admin.bilan-ligne", "source", sources.get(x.getKey()).nom(), "entrees", Montants.nombre(v[0]),
                        "sorties", Montants.nombre(v[1]), "net", (v[0] - v[1] >= 0 ? "+" : "") + Montants.nombre(v[0] - v[1]),
                        "nombre", Montants.nombre(v[2]));
            }
            t.envoyer(s, "admin.bilan-total", "entrees", Montants.nombre(entrees), "sorties", Montants.nombre(sorties),
                    "net", (entrees - sorties >= 0 ? "+" : "") + Montants.nombre(entrees - sorties));
        }));
    }

    private void statut(CommandSender s) {
        String[] e = plugin.journal().etat();
        Textes t = plugin.textes();
        String oui = t.texte("admin.oui");
        String non = t.texte("admin.non");
        t.envoyer(s, "admin.statut", "mouvements", e[0], "cout", e[1], "sans-regle", e[2], "attente", e[3],
                "recents", e[6], "cout-recents", e[7],
                "ecriture", e[4], "erreur", e[5].isEmpty() ? "-" : e[5],
                "essentials", plugin.essentialsBranche() ? oui : non, "coffres", plugin.coffresDisponibles() ? oui : non);
        String[] b = plugin.banque().etat();
        t.envoyer(s, "admin.statut-banque", "mouvements", b[0], "cout", b[1], "recents", b[2], "cout-recents", b[3],
                "sans-regle", b[4], "branchee", Boolean.parseBoolean(b[5]) ? oui : non, "reprise", b[6]);
    }

    private static int entier(String s, int defaut) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return defaut;
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, String @NotNull [] args) {
        List<String> out = new ArrayList<>();
        if (cmd.getName().equalsIgnoreCase("shmoney")) {
            if (args.length == 1) {
                for (String a : ADMIN) {
                    if (a.startsWith(args[0].toLowerCase(Locale.ROOT)) && sender.hasPermission("shmoney.admin." + a)) {
                        out.add(a);
                    }
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("journal") && sender.hasPermission("shmoney.admin.journal")) {
                joueurs(sender, args[1], out);
            }
            return out;
        }
        if (args.length == 1 && sender.hasPermission("shmoney.autres")) {
            joueurs(sender, args[0], out);
        }
        if (args.length == 1 && sender instanceof Player && sender.hasPermission("shmoney.use")
                && plugin.reglages().banqueMotMoney.startsWith(args[0].toLowerCase(Locale.ROOT))) {
            out.add(plugin.reglages().banqueMotMoney);
        }
        return out;
    }

    private static void joueurs(CommandSender sender, String debut, List<String> out) {
        String d = debut.toLowerCase(Locale.ROOT);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if ((!(sender instanceof Player v) || v.canSee(p)) && p.getName().toLowerCase(Locale.ROOT).startsWith(d)) {
                out.add(p.getName());
            }
        }
    }
}
