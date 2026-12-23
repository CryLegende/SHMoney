package org.Cry_Legende.sHMoney;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Un joueur rendu muet n'écrit pas non plus de petit mot. LiteBans se lit par son API, par réflexion : une requête en base,
 * donc hors du fil principal. Sans LiteBans, personne n'est muet ici.
 */
final class Muets {

    private final SHMoney plugin;
    private volatile Method base;
    private volatile Method muet;

    Muets(SHMoney plugin) {
        this.plugin = plugin;
    }

    /** À refaire quand LiteBans démarre ou s'arrête. */
    void brancher() {
        Method b = null;
        Method m = null;
        Plugin liteBans = plugin.getServer().getPluginManager().getPlugin("LiteBans");
        if (liteBans != null && liteBans.isEnabled()) {
            try {
                Class<?> api = Class.forName("litebans.api.Database", true, liteBans.getClass().getClassLoader());
                b = api.getMethod("get");
                m = api.getMethod("isPlayerMuted", UUID.class, String.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                plugin.getLogger().warning("API de LiteBans introuvable : un joueur muet peut encore écrire un petit mot (" + e + ").");
            }
        }
        base = b;
        muet = m;
    }

    /** Donne la réponse sur le fil principal, au tick suivant au plus tôt ; un joueur parti entre-temps n'en reçoit pas. */
    void demander(Player p, Consumer<Boolean> suite) {
        BukkitScheduler s = plugin.getServer().getScheduler();
        Method b = base;
        Method m = muet;
        if (b == null || m == null) {
            s.runTask(plugin, () -> repondre(p, suite, false));
            return;
        }
        UUID id = p.getUniqueId();
        InetSocketAddress adresse = p.getAddress();
        String ip = adresse == null || adresse.getAddress() == null ? null : adresse.getAddress().getHostAddress();
        s.runTaskAsynchronously(plugin, () -> {
            boolean r = false;
            try {
                r = (boolean) m.invoke(b.invoke(null), id, ip);
            } catch (ReflectiveOperationException | RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Lecture du mute de " + p.getName() + " impossible dans LiteBans", e);
            }
            boolean reponse = r;
            if (plugin.isEnabled()) {
                s.runTask(plugin, () -> repondre(p, suite, reponse));
            }
        });
    }

    private static void repondre(Player p, Consumer<Boolean> suite, boolean muet) {
        if (p.isOnline()) {
            suite.accept(muet);
        }
    }
}
