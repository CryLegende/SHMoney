package org.Cry_Legende.sHMoney;

import com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI;
import com.bgsoftware.superiorskyblock.api.enums.BankAction;
import com.bgsoftware.superiorskyblock.api.events.IslandEvent;
import com.bgsoftware.superiorskyblock.api.handlers.GridManager;
import com.bgsoftware.superiorskyblock.api.island.Island;
import com.bgsoftware.superiorskyblock.api.island.bank.BankTransaction;
import com.bgsoftware.superiorskyblock.api.wrappers.SuperiorPlayer;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Seule classe qui touche à SuperiorSkyblock2 : jamais chargée sans lui. Écoute chaque transaction de banque d'île
 * (IslandBankTransactionEvent, lu par réflexion : une version qui ne l'a pas laisse l'historique de la banque coupé),
 * trouve l'île d'un joueur et lit l'ancien historique des banques pour la reprise.
 */
final class LienIle implements Listener {

    static final String EVENEMENT = "com.bgsoftware.superiorskyblock.api.events.IslandBankTransactionEvent";
    private static final String SSB = "SuperiorSkyblock2";

    /** L'île d'un joueur : son identifiant, l'argent de sa banque, le plafond des dépôts (négatif = sans plafond). */
    record Infos(UUID ile, BigDecimal solde, BigDecimal limite) {
    }

    private final SHMoney plugin;
    private final Banque banque;
    private final MethodHandle transaction;
    private final MethodHandle admin;

    private LienIle(SHMoney plugin, Banque banque, Class<?> evenement) throws ReflectiveOperationException {
        MethodHandles.Lookup l = MethodHandles.publicLookup();
        this.plugin = plugin;
        this.banque = banque;
        this.transaction = l.findVirtual(evenement, "getTransaction", MethodType.methodType(BankTransaction.class));
        this.admin = l.findVirtual(evenement, "isAdmin", MethodType.methodType(boolean.class));
    }

    /** Vrai si SuperiorSkyblock2 est là et que ses classes se chargent. */
    static boolean present(PluginManager pm) {
        if (!pm.isPluginEnabled(SSB)) {
            return false;
        }
        try {
            Class.forName("com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI");
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Branche l'historique des banques ; faux si SuperiorSkyblock2 n'a pas l'événement des transactions. */
    static boolean brancher(SHMoney plugin, Banque banque) {
        PluginManager pm = plugin.getServer().getPluginManager();
        Plugin ssb = pm.getPlugin(SSB);
        if (ssb == null || !ssb.isEnabled()) {
            return false;
        }
        try {
            Class<? extends Event> ev = Class.forName(EVENEMENT, true, ssb.getClass().getClassLoader()).asSubclass(Event.class);
            LienIle lien = new LienIle(plugin, banque, ev);
            pm.registerEvent(ev, lien, EventPriority.MONITOR, (l, e) -> {
                if (ev.isInstance(e)) {
                    lien.transaction(e);
                }
            }, plugin, false);
            return true;
        } catch (ReflectiveOperationException | ClassCastException | LinkageError e) {
            return false;
        }
    }

    /**
     * Une transaction faite. Membre : dépôt ou retrait d'un membre de l'île. Administration : le plugin qui l'a demandée
     * donne la source (sources.yml), une commande sans autre plugin donne la source des commandes. Seules les transactions
     * réussies vont au journal ; rien ici ne change l'argent.
     */
    private void transaction(Event e) {
        long t0 = System.nanoTime();
        try {
            BankTransaction t = (BankTransaction) transaction.invoke(e);
            if (t == null) {
                return;
            }
            BankAction a = t.getAction();
            if (a != BankAction.DEPOSIT_COMPLETED && a != BankAction.WITHDRAW_COMPLETED) {
                return;
            }
            BigDecimal montant = t.getAmount();
            if (montant == null || montant.signum() <= 0) {
                return;
            }
            Island ile = ((IslandEvent) e).getIsland();
            Sources sources = plugin.sources();
            String source;
            if (!(boolean) admin.invoke(e)) {
                source = sources.banqueMembre;
            } else {
                Attribution.Origine o = plugin.attribution().trouver(sources::reglesDeClasse, SSB);
                if (o == null) {
                    source = sources.banqueCommande;
                } else {
                    source = sources.source(o.plugin(), o.classes());
                    if (source.equals(sources.inconnu) && !sources.connu(o.plugin())) {
                        banque.sansRegle(o.plugin());
                    }
                }
            }
            banque.noter(new RegroupementBanque.Mouvement(ile.getUniqueId(), System.currentTimeMillis(), source, t.getPlayer(),
                    a == BankAction.DEPOSIT_COMPLETED, montant.doubleValue()), System.nanoTime() - t0);
        } catch (Throwable x) {
            plugin.getLogger().warning("Banque : transaction illisible (" + x + ").");
        }
    }

    /** L'île d'un joueur, ou null. */
    static Infos infos(UUID joueur) {
        SuperiorPlayer sp = SuperiorSkyblockAPI.getPlayer(joueur);
        Island ile = sp == null ? null : sp.getIsland();
        if (ile == null) {
            return null;
        }
        return new Infos(ile.getUniqueId(), ile.getIslandBank().getBalance(), ile.getBankLimit());
    }

    /** L'identifiant de l'île d'un joueur, ou null. */
    static UUID ile(UUID joueur) {
        SuperiorPlayer sp = SuperiorSkyblockAPI.getPlayer(joueur);
        Island ile = sp == null ? null : sp.getIsland();
        return ile == null ? null : ile.getUniqueId();
    }

    /** L'argent de la banque d'une île, ou null si elle n'existe plus. */
    static BigDecimal solde(UUID ile) {
        Island i = SuperiorSkyblockAPI.getIslandByUUID(ile);
        return i == null ? null : i.getIslandBank().getBalance();
    }

    /** Le pseudo d'un joueur que SuperiorSkyblock2 connaît, ou null. */
    static String nom(UUID joueur) {
        SuperiorPlayer sp = SuperiorSkyblockAPI.getPlayer(joueur);
        return sp == null ? null : sp.getName();
    }

    /** Les transactions réussies de toutes les banques faites avant « avant » et après « depuis » (ancien historique). */
    static List<RegroupementBanque.Mouvement> anciens(Sources sources, long avant, long depuis) {
        List<RegroupementBanque.Mouvement> out = new ArrayList<>();
        GridManager grille = SuperiorSkyblockAPI.getGrid();
        if (grille == null) {
            return out;
        }
        for (Island ile : new ArrayList<>(grille.getIslands())) {
            List<BankTransaction> liste;
            try {
                liste = ile.getIslandBank().getAllTransactions();
            } catch (RuntimeException e) {
                continue;
            }
            for (BankTransaction t : liste) {
                BankAction a = t.getAction();
                if ((a != BankAction.DEPOSIT_COMPLETED && a != BankAction.WITHDRAW_COMPLETED) || t.getTime() >= avant
                        || t.getTime() < depuis || t.getAmount() == null || t.getAmount().signum() <= 0) {
                    continue;
                }
                out.add(Banque.ancien(sources, ile.getUniqueId(), t.getPlayer(), a == BankAction.DEPOSIT_COMPLETED, t.getTime(),
                        t.getAmount().doubleValue()));
            }
        }
        return out;
    }
}
