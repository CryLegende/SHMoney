package org.Cry_Legende.sHMoney;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le plugin qui a causé un changement de solde : en remontant l'appel en cours, la première classe chargée par un plugin
 * qui n'est pas ignoré (EssentialsX, Vault, SHMoney, ceux de journal.plugins-ignores). Le plugin de chaque chargeur de
 * classes est retenu ; tout fil, sans verrou.
 */
final class Attribution {

    /** Le plugin trouvé et, s'il a des règles par classe, les classes de ce plugin présentes dans l'appel. */
    record Origine(String plugin, List<String> classes) {
    }

    private record Commande(String texte, long quand) {
    }

    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    /** Chargeur de classes -> nom du plugin, « » si ce n'est pas celui d'un plugin. */
    private final Map<ClassLoader, String> plugins = new ConcurrentHashMap<>();
    private final Map<UUID, Commande> commandes = new ConcurrentHashMap<>();
    private volatile Set<String> ignores = Set.of();

    void ignorer(Set<String> noms) {
        Set<String> s = ConcurrentHashMap.newKeySet();
        for (String n : noms) {
            s.add(n.toLowerCase(Locale.ROOT));
        }
        ignores = s;
    }

    /** Un plugin a été chargé ou arrêté : les chargeurs retenus sont oubliés. */
    void oublierChargeurs() {
        plugins.clear();
    }

    /**
     * Le premier plugin non ignoré en remontant l'appel. Si « classesUtiles » le dit, la suite de l'appel est parcourue pour
     * relever toutes ses classes (règles « Plugin@classe » de sources.yml) ; sinon la recherche s'arrête là.
     */
    Origine trouver(Predicate<String> classesUtiles) {
        return trouver(classesUtiles, null);
    }

    /** Pareil, en sautant aussi ce plugin (celui qui a lancé l'événement écouté). */
    Origine trouver(Predicate<String> classesUtiles, String sauter) {
        return WALKER.walk(frames -> {
            Iterator<StackWalker.StackFrame> it = frames.iterator();
            String trouve = null;
            List<String> classes = null;
            while (it.hasNext()) {
                Class<?> c = it.next().getDeclaringClass();
                String p = plugin(c);
                if (p == null || p.equalsIgnoreCase(sauter)) {
                    continue;
                }
                if (trouve == null) {
                    trouve = p;
                    classes = new ArrayList<>(4);
                    classes.add(c.getName());
                    if (!classesUtiles.test(p)) {
                        break;
                    }
                } else if (p.equals(trouve) && classes.size() < 64) {
                    classes.add(c.getName());
                }
            }
            return trouve == null ? null : new Origine(trouve, classes);
        });
    }

    /** Le plugin d'une classe, ou null si elle n'est pas d'un plugin ou d'un plugin ignoré. */
    private String plugin(Class<?> c) {
        ClassLoader cl = c.getClassLoader();
        if (cl == null) {
            return null;
        }
        String p = plugins.computeIfAbsent(cl, Attribution::pluginDe);
        return p.isEmpty() || ignores.contains(p.toLowerCase(Locale.ROOT)) ? null : p;
    }

    private static String pluginDe(ClassLoader cl) {
        for (Plugin pl : Bukkit.getPluginManager().getPlugins()) {
            if (pl.getClass().getClassLoader() == cl) {
                return pl.getName();
            }
        }
        return "";
    }

    /** Dernière commande tapée par un joueur (« /kit pvp »), pour nommer un changement fait par EssentialsX lui-même. */
    void commande(UUID joueur, String texte) {
        String t = texte.length() > 40 ? texte.substring(0, 40) : texte;
        commandes.put(joueur, new Commande(t, System.currentTimeMillis()));
    }

    /** La commande tapée par ce joueur dans les 3 dernières secondes, ou « ». */
    String commandeRecente(UUID joueur) {
        Commande c = commandes.get(joueur);
        return c != null && System.currentTimeMillis() - c.quand() <= 3000 ? c.texte() : "";
    }

    void depart(UUID joueur) {
        commandes.remove(joueur);
    }
}
