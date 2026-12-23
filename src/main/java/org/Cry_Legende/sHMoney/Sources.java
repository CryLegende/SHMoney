package org.Cry_Legende.sHMoney;

import org.bukkit.Material;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/**
 * sources.yml : les sources d'argent (nom affiché, icône) et la règle qui donne la source d'un mouvement d'après le plugin
 * qui l'a causé. Une règle « Plugin@début.du.nom.de.classe » passe avant la règle du plugin seul. La section « details » dit
 * quels plugins annoncent les objets de leurs ventes, et comment.
 */
final class Sources {

    /** Sections de sources.yml dont les entrées sont celles du serveur : les exemples du jar n'y sont jamais ajoutés. */
    static final String[] CONTENUS = {"sources", "regles", "regles-par-classe"};

    record Source(String id, String nom, String icone, boolean detailMenu) {
        /** L'icône en matière (papier si elle n'existe pas) ; seulement avec le serveur lancé. */
        Material materiau() {
            Material m = Material.matchMaterial(icone);
            return m != null && m.isItem() ? m : Material.PAPER;
        }
    }

    private final Map<String, Source> sources;
    private final Map<String, String> parPlugin;
    /** Par plugin : {préfixe de classe, source}, le plus long préfixe d'abord. */
    private final Map<String, List<String[]>> parClasse;
    final String inconnu;
    final String sansPlugin;
    final String staff;
    final String envoi;
    final String vente;
    /** Banque d'île : dépôt ou retrait d'un membre, commande d'administration sans plugin, ancien dépôt sans joueur. */
    final String banqueMembre;
    final String banqueCommande;
    final String banqueAncien;
    /** Les événements qui donnent les objets d'une vente ou d'un achat. */
    final List<LienDetails.Regle> details;
    private final Set<String> pluginsAvecDetails = new HashSet<>();
    private final Set<String> sourcesAvecDetails;

    private Sources(Map<String, Source> sources, Map<String, String> parPlugin, Map<String, List<String[]>> parClasse,
                    String inconnu, String sansPlugin, String staff, String envoi, String vente,
                    String banqueMembre, String banqueCommande, String banqueAncien,
                    List<LienDetails.Regle> details, Set<String> sourcesAvecDetails) {
        this.sources = sources;
        this.parPlugin = parPlugin;
        this.parClasse = parClasse;
        this.inconnu = inconnu;
        this.sansPlugin = sansPlugin;
        this.staff = staff;
        this.envoi = envoi;
        this.vente = vente;
        this.banqueMembre = banqueMembre;
        this.banqueCommande = banqueCommande;
        this.banqueAncien = banqueAncien;
        this.details = List.copyOf(details);
        for (LienDetails.Regle d : details) {
            pluginsAvecDetails.add(d.plugin().toLowerCase(Locale.ROOT));
        }
        this.sourcesAvecDetails = Set.copyOf(sourcesAvecDetails);
    }

    static Sources lire(YamlConfiguration y) {
        Map<String, Source> sources = new LinkedHashMap<>();
        ConfigurationSection s = y.getConfigurationSection("sources");
        if (s == null || s.getKeys(false).isEmpty()) {
            throw new IllegalArgumentException("sources.yml : section « sources » vide");
        }
        for (String id : s.getKeys(false)) {
            ConfigurationSection d = s.getConfigurationSection(id);
            if (d == null) {
                throw new IllegalArgumentException("sources.yml : sources." + id + " doit contenir nom et icone");
            }
            sources.put(id, source(id, d));
        }
        // Une source que le fichier du serveur n'a pas encore (nouvelle version) prend le nom et l'icône du jar.
        Configuration jar = y.getDefaults();
        ConfigurationSection sj = jar == null ? null : jar.getConfigurationSection("sources");
        if (sj != null) {
            for (String id : sj.getKeys(false)) {
                ConfigurationSection d = sj.getConfigurationSection(id);
                if (d != null && !sources.containsKey(id)) {
                    sources.put(id, source(id, d));
                }
            }
        }
        Map<String, String> parPlugin = new HashMap<>();
        Map<String, List<String[]>> parClasse = new HashMap<>();
        ConfigurationSection r = y.getConfigurationSection("regles");
        if (r != null) {
            for (String cle : r.getKeys(false)) {
                String id = r.getString(cle, "");
                if (!sources.containsKey(id)) {
                    throw new IllegalArgumentException("sources.yml : regles." + cle + " vise une source inconnue (" + id + ")");
                }
                parPlugin.put(cle.toLowerCase(Locale.ROOT), id);
            }
        }
        int n = 0;
        for (Map<?, ?> m : y.getMapList("regles-par-classe")) {
            n++;
            String plugin = String.valueOf(m.get("plugin"));
            String classe = String.valueOf(m.get("classe"));
            String id = String.valueOf(m.get("source"));
            if (m.get("plugin") == null || m.get("classe") == null || !sources.containsKey(id)) {
                throw new IllegalArgumentException("sources.yml : regles-par-classe n°" + n + " incomplète ou source inconnue (" + id + ")");
            }
            parClasse.computeIfAbsent(plugin.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(new String[]{classe, id});
        }
        for (List<String[]> l : parClasse.values()) {
            l.sort((x, z) -> Integer.compare(z[0].length(), x[0].length()));
        }
        String inconnu = verifier(sources, y.getString("cas.plugin-sans-regle", "autre"), "cas.plugin-sans-regle");
        String sansPlugin = verifier(sources, y.getString("cas.sans-plugin", "serveur"), "cas.sans-plugin");
        String staff = verifier(sources, y.getString("cas.commande-eco", "staff"), "cas.commande-eco");
        String envoi = verifier(sources, y.getString("cas.envoi", "envoi"), "cas.envoi");
        String vente = verifier(sources, y.getString("cas.vente-essentials", "boutique"), "cas.vente-essentials");
        String membre = verifier(sources, y.getString("cas.banque-membre", "membre"), "cas.banque-membre");
        String commande = verifier(sources, y.getString("cas.banque-commande", "staff"), "cas.banque-commande");
        String ancien = verifier(sources, y.getString("cas.banque-ancien", "coffres"), "cas.banque-ancien");
        // dans le .yml, les clés ont la casse des noms de plugins : la recherche, elle, ne dépend pas de la casse
        return new Sources(Collections.unmodifiableMap(sources), parPlugin, parClasse, inconnu, sansPlugin, staff, envoi, vente,
                membre, commande, ancien, details(y), new HashSet<>(y.getStringList("details.sources")));
    }

    private static List<LienDetails.Regle> details(YamlConfiguration y) {
        List<LienDetails.Regle> out = new ArrayList<>();
        for (Map<?, ?> m : y.getMapList("details.evenements")) {
            String ou = "sources.yml : details.evenements n°" + (out.size() + 1);
            for (String cle : List.of("plugin", "evenement", "sens", "joueur", "objet", "montant")) {
                if (m.get(cle) == null) {
                    throw new IllegalArgumentException(ou + ", « " + cle + " » absent");
                }
            }
            String sens = String.valueOf(m.get("sens"));
            if (!sens.equals("entree") && !sens.equals("sortie")) {
                throw new IllegalArgumentException(ou + ", sens : entree ou sortie (" + sens + ")");
            }
            out.add(new LienDetails.Regle(String.valueOf(m.get("plugin")), String.valueOf(m.get("evenement")), sens.equals("entree"),
                    String.valueOf(m.get("joueur")), String.valueOf(m.get("objet")),
                    m.get("quantite") == null ? "" : String.valueOf(m.get("quantite")), String.valueOf(m.get("montant"))));
        }
        return out;
    }

    private static Source source(String id, ConfigurationSection d) {
        return new Source(id, d.getString("nom", id), d.getString("icone", "PAPER"), d.getBoolean("detail-menu", false));
    }

    private static String verifier(Map<String, Source> sources, String id, String cle) {
        if (!sources.containsKey(id)) {
            throw new IllegalArgumentException("sources.yml : " + cle + " vise une source inconnue (" + id + ")");
        }
        return id;
    }

    /** La source d'un mouvement causé par ce plugin, depuis ces classes (la règle de classe la plus précise d'abord). */
    String source(String plugin, List<String> classes) {
        String p = plugin.toLowerCase(Locale.ROOT);
        List<String[]> l = parClasse.get(p);
        if (l != null && classes != null) {
            for (String[] r : l) {
                for (String c : classes) {
                    if (c.startsWith(r[0])) {
                        return r[1];
                    }
                }
            }
        }
        return parPlugin.getOrDefault(p, inconnu);
    }

    /** Vrai si ce plugin a des règles par classe : il faut alors relever toutes ses classes dans l'appel. */
    boolean reglesDeClasse(String plugin) {
        return parClasse.containsKey(plugin.toLowerCase(Locale.ROOT));
    }

    /** Vrai si ce plugin a une règle (sinon ses mouvements vont dans la source des plugins sans règle). */
    boolean connu(String plugin) {
        String p = plugin.toLowerCase(Locale.ROOT);
        return parPlugin.containsKey(p) || parClasse.containsKey(p);
    }

    /** Vrai si ce plugin annonce les objets de ses ventes. */
    boolean aDetails(String plugin) {
        return !plugin.isEmpty() && pluginsAvecDetails.contains(plugin.toLowerCase(Locale.ROOT));
    }

    /** Vrai si une ligne de cette source a d'habitude ses objets : sans eux, le menu dit qu'ils ne sont pas gardés. */
    boolean sourceAvecDetails(String id) {
        return sourcesAvecDetails.contains(id);
    }

    Source get(String id) {
        Source s = sources.get(id);
        return s != null ? s : new Source(id, id, "PAPER", false);
    }

    /** Vérifie que chaque icône est une matière d'objet (serveur lancé). */
    void verifierIcones() {
        for (Source s : sources.values()) {
            Material m = Material.matchMaterial(s.icone());
            if (m == null || !m.isItem()) {
                throw new IllegalArgumentException("sources.yml : sources." + s.id() + ".icone inconnue (" + s.icone() + ")");
            }
        }
    }

    Collection<Source> toutes() {
        return sources.values();
    }

    Set<String> ids() {
        return new HashSet<>(sources.keySet());
    }
}
