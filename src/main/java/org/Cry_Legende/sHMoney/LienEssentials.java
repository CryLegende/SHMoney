package org.Cry_Legende.sHMoney;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seule classe qui touche à EssentialsX, par réflexion (aucune dépendance à la compilation) : chaque changement de solde
 * (UserBalanceUpdateEvent, ancien et nouveau solde, cause) part au journal avec sa source ; l'événement de transaction
 * d'un /pay donne le nom de l'autre joueur, et le petit mot s'il y en a un, aux deux lignes.
 */
final class LienEssentials implements Listener {

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    private final SHMoney plugin;
    private final MethodHandle joueur;
    private final MethodHandle ancien;
    private final MethodHandle nouveau;
    private final MethodHandle cause;
    /** Dernier mouvement d'un /pay de chaque joueur, en attendant l'événement de transaction qui le suit. */
    private final Map<UUID, Journal.Mouvement> envois = new ConcurrentHashMap<>();
    private final Map<String, Method> noms = new ConcurrentHashMap<>();

    private LienEssentials(SHMoney plugin, Class<?> evenement) throws ReflectiveOperationException {
        this.plugin = plugin;
        this.joueur = LOOKUP.findVirtual(evenement, "getPlayer", MethodType.methodType(Player.class));
        this.ancien = LOOKUP.findVirtual(evenement, "getOldBalance", MethodType.methodType(BigDecimal.class));
        this.nouveau = LOOKUP.findVirtual(evenement, "getNewBalance", MethodType.methodType(BigDecimal.class));
        Class<?> causes = Class.forName("net.ess3.api.events.UserBalanceUpdateEvent$Cause", false, evenement.getClassLoader());
        this.cause = LOOKUP.findVirtual(evenement, "getCause", MethodType.methodType(causes));
    }

    /** Branche le journal sur EssentialsX ; faux si EssentialsX est absent ou n'a pas ces événements. */
    static boolean brancher(SHMoney plugin) {
        PluginManager pm = plugin.getServer().getPluginManager();
        Plugin ess = pm.getPlugin("Essentials");
        if (ess == null || !ess.isEnabled()) {
            return false;
        }
        ClassLoader cl = ess.getClass().getClassLoader();
        try {
            Class<? extends Event> solde = Class.forName("net.ess3.api.events.UserBalanceUpdateEvent", true, cl).asSubclass(Event.class);
            LienEssentials lien = new LienEssentials(plugin, solde);
            pm.registerEvent(solde, lien, EventPriority.MONITOR, (l, e) -> {
                if (solde.isInstance(e)) {
                    lien.solde(e);
                }
            }, plugin, false);
            try {
                Class<? extends Event> transaction = Class.forName("net.essentialsx.api.v2.events.TransactionEvent", true, cl).asSubclass(Event.class);
                MethodHandle demandeur = LOOKUP.findVirtual(transaction, "getRequester",
                        MethodType.methodType(Class.forName("com.earth2me.essentials.CommandSource", false, cl)));
                MethodHandle cible = LOOKUP.findVirtual(transaction, "getTarget",
                        MethodType.methodType(Class.forName("net.ess3.api.IUser", false, cl)));
                pm.registerEvent(transaction, lien, EventPriority.MONITOR, (l, e) -> {
                    if (transaction.isInstance(e)) {
                        lien.transaction(e, demandeur, cible);
                    }
                }, plugin, false);
            } catch (ReflectiveOperationException e) {
                plugin.getLogger().warning("EssentialsX sans événement de transaction : les /pay n'auront pas le nom de l'autre joueur.");
            }
            return true;
        } catch (ReflectiveOperationException | ClassCastException e) {
            plugin.getLogger().warning("EssentialsX sans événement de changement de solde : journal coupé (" + e + ").");
            return false;
        }
    }

    private void solde(Event e) {
        long t0 = System.nanoTime();
        try {
            Player p = (Player) joueur.invoke(e);
            BigDecimal avant = (BigDecimal) ancien.invoke(e);
            BigDecimal apres = (BigDecimal) nouveau.invoke(e);
            if (p == null || avant == null || apres == null) {
                return;
            }
            double delta = apres.subtract(avant).doubleValue();
            if (delta == 0) {
                return;
            }
            String c = String.valueOf(cause.invoke(e));
            Sources sources = plugin.sources();
            UUID id = p.getUniqueId();
            String source;
            String detail = "";
            String causePar = "";
            boolean envoi = "COMMAND_PAY".equals(c);
            if (envoi) {
                source = sources.envoi;
            } else {
                Attribution.Origine o = plugin.attribution().trouver(sources::reglesDeClasse);
                if (o == null) {
                    source = "COMMAND_ECO".equals(c) ? sources.staff : "COMMAND_SELL".equals(c) ? sources.vente : sources.sansPlugin;
                    if (source.equals(sources.sansPlugin)) {
                        detail = plugin.attribution().commandeRecente(id);
                    }
                } else {
                    causePar = o.plugin();
                    source = sources.source(o.plugin(), o.classes());
                    if (source.equals(sources.inconnu) && !sources.connu(o.plugin())) {
                        detail = o.plugin();
                        plugin.journal().sansRegle(o.plugin());
                    } else if (sources.get(source).detailMenu()) {
                        detail = titreMenu(p);
                    }
                }
            }
            Journal.Mouvement m = new Journal.Mouvement(id, System.currentTimeMillis(), delta, apres.doubleValue(), source, causePar, detail);
            if (envoi) {
                envois.put(id, m);
            }
            plugin.journal().noter(m, System.nanoTime() - t0);
        } catch (Throwable t) {
            plugin.getLogger().warning("Journal : changement de solde illisible (" + t + ").");
        }
    }

    private void transaction(Event e, MethodHandle demandeur, MethodHandle cible) {
        try {
            Object source = demandeur.invoke(e);
            Object recu = cible.invoke(e);
            Player payeur = source == null ? null : (Player) appeler(source, "getPlayer");
            String nomCible = recu == null ? null : String.valueOf(appeler(recu, "getName"));
            Object idCible = recu == null ? null : appeler(recu, "getUUID");
            Journal.Mouvement sortie = null;
            if (payeur != null && nomCible != null) {
                sortie = recent(payeur.getUniqueId());
                if (sortie != null) {
                    sortie.detail = nomCible;
                }
            }
            if (idCible instanceof UUID u && payeur != null) {
                Journal.Mouvement entree = recent(u);
                if (entree != null) {
                    entree.detail = payeur.getName();
                }
                if (!(appeler(e, "getAmount") instanceof BigDecimal montant) || montant.signum() <= 0) {
                    return;
                }
                // Destinataire hors ligne : prévenu à sa prochaine connexion, celui qui envoie le sait. Un joueur caché reçoit son
                // argent tout de suite, mais celui qui envoie lit la même chose : rien ne lui dit qu'il est là.
                Player la = Bukkit.getPlayer(u);
                if (la == null) {
                    plugin.journal().absence(u, payeur.getName(), montant.doubleValue());
                }
                if (la == null || !payeur.canSee(la)) {
                    plugin.textes().envoyer(payeur, "envoi.hors-ligne", "joueur", nomCible);
                }
                plugin.demandes().payee(payeur.getUniqueId(), u, montant);
                plugin.envoi().vire(payeur, u, nomCible, montant, sortie, entree);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("Journal : transaction illisible (" + t + ").");
        }
    }

    /** Le mouvement que ce joueur vient d'avoir par /pay, une seule fois. */
    private Journal.Mouvement recent(UUID joueur) {
        Journal.Mouvement m = envois.remove(joueur);
        return m != null && System.currentTimeMillis() - m.quand < 2000 ? m : null;
    }

    /** Appelle une méthode publique sans argument de l'objet (classe d'EssentialsX), retenue par classe et par nom. */
    private Object appeler(Object o, String methode) throws ReflectiveOperationException {
        String cle = o.getClass().getName() + "#" + methode;
        Method m = noms.get(cle);
        if (m == null) {
            m = o.getClass().getMethod(methode);
            noms.put(cle, m);
        }
        return m.invoke(o);
    }

    /** Titre du menu ouvert par le joueur à cet instant (achat fait dans un menu), ou « ». */
    private static String titreMenu(Player p) {
        try {
            if (!p.isOnline()) {
                return "";
            }
            InventoryView v = p.getOpenInventory();
            String t = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(v.title()).trim();
            return switch (v.getType()) {
                case CRAFTING, CREATIVE -> "";
                default -> t.length() > 60 ? t.substring(0, 60) : t;
            };
        } catch (RuntimeException e) {
            return "";
        }
    }

    void depart(UUID joueur) {
        envois.remove(joueur);
    }
}
