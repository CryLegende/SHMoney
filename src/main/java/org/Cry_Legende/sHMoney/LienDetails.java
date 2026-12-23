package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Les objets d'une vente ou d'un achat. Un plugin qui vend lance déjà un événement après chaque paiement : sources.yml
 * (section « details ») dit lequel et quelles méthodes donnent le joueur, l'objet, la quantité et le montant. Tout passe par
 * réflexion, sans dépendance à la compilation ; un événement introuvable ou qui a changé est dit une fois dans la console et
 * laissé de côté, le journal continue sans lui.
 */
final class LienDetails implements Listener {

    /** Une entrée de details.evenements ; « quantite » vide = celle de l'objet. */
    record Regle(String plugin, String evenement, boolean entree, String joueur, String objet, String quantite, String montant) {
    }

    /** « getPurchasedItem.getPrice » : des méthodes sans argument, appelées l'une sur le résultat de l'autre. */
    private record Chemin(Method[] methodes) {

        static Chemin de(Class<?> depart, String texte) throws NoSuchMethodException {
            String[] noms = texte.split("\\.");
            Method[] m = new Method[noms.length];
            Class<?> c = depart;
            for (int i = 0; i < noms.length; i++) {
                m[i] = c.getMethod(noms[i].trim());
                m[i].trySetAccessible();
                c = m[i].getReturnType();
            }
            return new Chemin(m);
        }

        Object lire(Object depart) throws ReflectiveOperationException {
            Object o = depart;
            for (Method m : methodes) {
                if (o == null) {
                    return null;
                }
                o = m.invoke(o);
            }
            return o;
        }
    }

    private record Lecture(Regle regle, Chemin joueur, Chemin objet, Chemin quantite, Chemin montant) {
    }

    /** Longueur au-delà de laquelle un nom d'objet garde seulement sa première couleur (dégradés). */
    private static final int NOM_MAX = 64;

    private final SHMoney plugin;
    /** Événements déjà signalés dans la console. */
    private final Set<String> signales = ConcurrentHashMap.newKeySet();
    private volatile Set<String> branches = Set.of();

    LienDetails(SHMoney plugin) {
        this.plugin = plugin;
    }

    /** Les plugins dont les ventes sont détaillées en ce moment. */
    Set<String> branches() {
        return branches;
    }

    /** Écoute les événements des plugins présents ; à refaire quand un de ces plugins démarre ou s'arrête, et au rechargement. */
    void brancher() {
        HandlerList.unregisterAll(this);
        PluginManager pm = plugin.getServer().getPluginManager();
        Set<String> trouves = new TreeSet<>();
        for (Regle r : plugin.sources().details) {
            Plugin vendeur = pm.getPlugin(r.plugin());
            if (vendeur == null || !vendeur.isEnabled()) {
                continue;
            }
            try {
                Class<? extends Event> c = Class.forName(r.evenement(), true, vendeur.getClass().getClassLoader()).asSubclass(Event.class);
                Lecture l = new Lecture(r, Chemin.de(c, r.joueur()), Chemin.de(c, r.objet()),
                        r.quantite().isEmpty() ? null : Chemin.de(c, r.quantite()), Chemin.de(c, r.montant()));
                pm.registerEvent(c, this, EventPriority.MONITOR, (x, e) -> {
                    if (c.isInstance(e)) {
                        noter(l, e);
                    }
                }, plugin, true);
                trouves.add(vendeur.getName());
            } catch (ReflectiveOperationException | ClassCastException | LinkageError | IllegalPluginAccessException e) {
                signaler(r, e);
            }
        }
        if (!trouves.equals(branches) && !trouves.isEmpty()) {
            plugin.getLogger().info("Détail des ventes branché sur " + String.join(", ", trouves) + ".");
        }
        branches = trouves;
    }

    /** Vrai si ce plugin est nommé dans la section « details ». */
    boolean concerne(String nom) {
        return plugin.sources().aDetails(nom);
    }

    private void signaler(Regle r, Throwable e) {
        if (signales.add(r.evenement() + (r.entree() ? "+" : "-"))) {
            plugin.getLogger().warning("sources.yml, details : " + r.evenement() + " de " + r.plugin() + " illisible, ses "
                    + (r.entree() ? "ventes" : "achats") + " n'auront pas leur détail (" + e + ").");
        }
    }

    private void noter(Lecture l, Event e) {
        try {
            UUID joueur = joueur(l.joueur().lire(e));
            if (joueur == null || !(l.objet().lire(e) instanceof ItemStack objet) || objet.isEmpty()
                    || !(l.montant().lire(e) instanceof Number montant)) {
                return;
            }
            Object q = l.quantite() == null ? null : l.quantite().lire(e);
            long quantite = q instanceof Number n ? n.longValue() : objet.getAmount();
            if (quantite > 0 && montant.doubleValue() > 0) {
                plugin.journal().noter(new Journal.Vendu(joueur, System.currentTimeMillis(), l.regle().plugin(), l.regle().entree(),
                        objet.getType().getKey().getKey(), nom(objet), quantite, montant.doubleValue()));
            }
        } catch (ReflectiveOperationException | RuntimeException x) {
            signaler(l.regle(), x);
        }
    }

    private static UUID joueur(Object o) {
        return o instanceof UUID u ? u : o instanceof OfflinePlayer p ? p.getUniqueId() : null;
    }

    /** Le nom donné à un objet (codes &amp;), vide pour un objet ordinaire : le client le nomme alors dans sa langue. */
    private static String nom(ItemStack objet) {
        if (!objet.hasItemMeta()) {
            return "";
        }
        ItemMeta m = objet.getItemMeta();
        Component nom = m.hasDisplayName() ? m.displayName() : m.hasItemName() ? m.itemName() : null;
        return nom == null ? "" : court(nom);
    }

    static String court(Component nom) {
        String t = Textes.LEGACY.serialize(nom);
        if (t.length() <= NOM_MAX) {
            return t;
        }
        String brut = PlainTextComponentSerializer.plainText().serialize(nom).trim();
        TextColor couleur = couleur(nom);
        return (couleur == null ? "" : "&" + couleur.asHexString()) + (brut.length() > NOM_MAX ? brut.substring(0, NOM_MAX) : brut);
    }

    /** La première couleur d'un texte, ou null. */
    private static TextColor couleur(Component c) {
        if (c.color() != null) {
            return c.color();
        }
        for (Component enfant : c.children()) {
            TextColor t = couleur(enfant);
            if (t != null) {
                return t;
            }
        }
        return null;
    }
}
