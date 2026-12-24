package org.Cry_Legende.sHMoney;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
    /** Joueurs dont la réponse n'est pas encore là : une commande retapée pendant ce temps ne part pas une seconde fois. */
    private final Set<UUID> attendus = ConcurrentHashMap.newKeySet();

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
        UUID id = p.getUniqueId();
        if (!attendus.add(id)) {
            plugin.envoi().refuser(p, "mot.patientez");
            return;
        }
        if (b == null || m == null) {
            s.runTask(plugin, () -> repondre(p, suite, false));
            return;
        }
        InetSocketAddress adresse = p.getAddress();
        String ip = adresse == null || adresse.getAddress() == null ? null : adresse.getAddress().getHostAddress();
        s.runTaskAsynchronously(plugin, () -> {
            boolean r = false;
            try {
                r = (boolean) m.invoke(b.invoke(null), id, ip);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.WARNING, "Lecture du mute de " + p.getName() + " impossible dans LiteBans", e);
            }
            boolean reponse = r;
            if (plugin.isEnabled()) {
                s.runTask(plugin, () -> repondre(p, suite, reponse));
            }
        });
    }

    private void repondre(Player p, Consumer<Boolean> suite, boolean muet) {
        attendus.remove(p.getUniqueId());
        if (SHMoney.present(p)) {
            suite.accept(muet);
        }
    }
}
