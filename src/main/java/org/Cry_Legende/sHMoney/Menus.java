package org.Cry_Legende.sHMoney;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Le menu de /money et ses pages, entièrement décrits dans menus.yml. Les données d'un joueur (journal, coffres) sont lues
 * hors du fil principal, puis le menu est ouvert ou rempli de nouveau sur le fil principal.
 */
final class Menus implements Listener {

    private static final Pattern VALEUR = Pattern.compile("\\{([a-z0-9:_-]+)}");
    private static final Pattern CONDITION = Pattern.compile("^\\[(si|sinon):([^\\]]+)]");
    static final String ACCUEIL = "accueil";
    static final String HISTORIQUE = "historique";
    static final String GAINS = "gains";
    static final String GAGNER = "gagner";
    static final String MONNAIES = "monnaies";
    static final String ENVOYER = "envoyer";
    static final String BANQUE = "banque";

    /** Un menu ouvert : sa page, son état et l'action de chaque case. */
    private static final class Ecran implements InventoryHolder {
        final UUID joueur;
        final String page;
        int numero;
        int filtre;
        /** Page banque : l'île dont l'historique est montré. */
        UUID ile;
        Inventory inventaire;
        final Map<Integer, List<String>> actions = new HashMap<>();

        Ecran(UUID joueur, String page, int numero, int filtre) {
            this.joueur = joueur;
            this.page = page;
            this.numero = numero;
            this.filtre = filtre;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventaire;
        }
    }

    /** Valeurs d'un remplissage : {cle} -> texte, conditions [si:cle]. */
    private record Valeurs(Map<String, String> textes, Map<String, Boolean> conditions) {
        static Valeurs vide() {
            return new Valeurs(new HashMap<>(), new HashMap<>());
        }
    }

    private final SHMoney plugin;
    private final Map<UUID, Long> derniersClics = new ConcurrentHashMap<>();
    private volatile YamlConfiguration menus;
    /** menus.yml du jar : une page absente du fichier du serveur (nouvelle version) est prise ici. */
    private final YamlConfiguration jar = new YamlConfiguration();

    Menus(SHMoney plugin, YamlConfiguration menus) {
        this.plugin = plugin;
        this.menus = menus;
        try (java.io.InputStream in = plugin.getResource("menus.yml")) {
            if (in != null) {
                jar.loadFromString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            plugin.getLogger().warning("menus.yml du jar illisible : " + e.getMessage());
        }
    }

    void recharger(YamlConfiguration nouveaux) {
        this.menus = nouveaux;
    }

    /** Une page de menus.yml, ou celle du jar si le fichier du serveur ne l'a pas. */
    private ConfigurationSection page(String nom) {
        ConfigurationSection s = menus.getConfigurationSection(nom);
        return s != null ? s : jar.getConfigurationSection(nom);
    }

    private String global(String cle, String defaut) {
        String v = menus.getString(cle);
        return v != null ? v : jar.getString(cle, defaut);
    }

    // ------------------------------------------------------------------ ouverture

    /** Ouvre une page (ou la remplit de nouveau si elle est déjà ouverte), après lecture des données du joueur. */
    void ouvrir(Player p, String page, int numero, int filtre) {
        ConfigurationSection s = page(page);
        if (s == null) {
            plugin.getLogger().warning("menus.yml : page « " + page + " » absente.");
            return;
        }
        if (BANQUE.equals(page)) {
            UUID ile = plugin.ileDisponible() && plugin.banque() != null ? LienIle.ile(p.getUniqueId()) : null;
            if (ile == null) {
                plugin.textes().envoyer(p, "banque.sans-ile");
                plugin.reglages().sonErreur.jouer(p);
                return;
            }
            int parPage = Math.max(1, cases(s, "cases").size());
            plugin.banque().vue(ile, filtre, numero * parPage, parPage).whenComplete((b, e) -> {
                if (e != null) {
                    plugin.getLogger().warning("Menu banque de " + p.getName() + " : " + e);
                }
                if (plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, () -> afficher(p, page, numero, filtre, null, List.of(), ile, b));
                }
            });
            return;
        }
        if (ENVOYER.equals(page)) {
            plugin.journal().destinataires(p.getUniqueId(), plugin.sources().envoi, Math.max(0, s.getInt("recents", 9)))
                    .whenComplete((l, e) -> {
                        if (plugin.isEnabled()) {
                            Bukkit.getScheduler().runTask(plugin, () -> afficher(p, page, numero, filtre, null, l == null ? List.of() : l, null, null));
                        }
                    });
            return;
        }
        int parPage = HISTORIQUE.equals(page) ? cases(s, "cases").size() : ACCUEIL.equals(page) ? 3 : 0;
        int debut = HISTORIQUE.equals(page) ? numero * parPage : 0;
        boolean totaux = ACCUEIL.equals(page) || GAINS.equals(page);
        if (parPage == 0 && !totaux) {
            Bukkit.getScheduler().runTask(plugin, () -> afficher(p, page, numero, filtre, null, List.of(), null, null));
            return;
        }
        plugin.journal().instantane(p.getUniqueId(), HISTORIQUE.equals(page) ? filtre : 0, debut, parPage)
                .whenComplete((i, e) -> {
                    if (e != null) {
                        plugin.getLogger().warning("Menu " + page + " de " + p.getName() + " : " + e);
                    }
                    if (plugin.isEnabled()) {
                        Bukkit.getScheduler().runTask(plugin, () -> afficher(p, page, numero, filtre, i, List.of(), null, null));
                    }
                });
    }

    private void afficher(Player p, String page, int numero, int filtre, Journal.Instantane i, List<String> recents,
                          UUID ile, Banque.Vue vue) {
        if (!p.isOnline()) {
            return;
        }
        ConfigurationSection s = page(page);
        if (s == null) {
            return;
        }
        Ecran ecran = null;
        Inventory haut = p.getOpenInventory().getTopInventory();
        if (haut.getHolder(false) instanceof Ecran ouvert && ouvert.page.equals(page)
                && haut.getSize() == Math.max(1, Math.min(6, s.getInt("lignes", 6))) * 9) {
            ecran = ouvert;
            ecran.numero = numero;
            ecran.filtre = filtre;
        }
        boolean nouveau = ecran == null;
        Valeurs v = valeursAccueil(p, i);
        if (nouveau) {
            ecran = new Ecran(p.getUniqueId(), page, numero, filtre);
            ecran.inventaire = Bukkit.createInventory(ecran, Math.max(1, Math.min(6, s.getInt("lignes", 6))) * 9,
                    Textes.objet(remplir(p, s.getString("titre", ""), v)));
        }
        ecran.ile = ile;
        remplir(p, ecran, s, i, v, recents, vue);
        if (nouveau) {
            p.openInventory(ecran.inventaire);
        }
    }

    private void remplir(Player p, Ecran ecran, ConfigurationSection s, Journal.Instantane i, Valeurs v, List<String> recents,
                         Banque.Vue vue) {
        Inventory inv = ecran.inventaire;
        inv.clear();
        ecran.actions.clear();
        Material accent = Material.matchMaterial(global("accent", "GRAY_STAINED_GLASS_PANE"));
        if (accent != null && accent.isItem()) {
            ItemStack pane = new ItemStack(accent);
            ItemMeta m = pane.getItemMeta();
            m.setHideTooltip(true);
            pane.setItemMeta(m);
            for (int k : cases(s, "accent")) {
                if (k >= 0 && k < inv.getSize()) {
                    inv.setItem(k, pane);
                }
            }
        }
        Material vitre = Material.matchMaterial(global("bordure", "BLACK_STAINED_GLASS_PANE"));
        if (vitre != null && vitre.isItem()) {
            ItemStack pane = new ItemStack(vitre);
            ItemMeta m = pane.getItemMeta();
            m.setHideTooltip(true);
            pane.setItemMeta(m);
            int lignes = inv.getSize() / 9;
            if (s.getBoolean("bordure", true)) {
                for (int k = 0; k < inv.getSize(); k++) {
                    int r = k / 9;
                    int c = k % 9;
                    if (r == 0 || r == lignes - 1 || c == 0 || c == 8) {
                        inv.setItem(k, pane);
                    }
                }
            }
            for (int k : cases(s, "vitres")) {
                if (k >= 0 && k < inv.getSize()) {
                    inv.setItem(k, pane);
                }
            }
        }
        switch (ecran.page) {
            case HISTORIQUE -> historique(p, ecran, s, i);
            case GAINS -> gains(p, ecran, s, i, v);
            case GAGNER -> objets(p, ecran, s.getConfigurationSection("objets"), v, palier(p));
            case ENVOYER -> envoyer(p, ecran, s, v, recents);
            case BANQUE -> banque(p, ecran, s, vue);
            default -> objets(p, ecran, s.getConfigurationSection("objets"), v, 0);
        }
        if (!ACCUEIL.equals(ecran.page)) {
            // une page peut avoir son propre retour (case, objet et actions) ; sinon le retour commun vers l'accueil
            ConfigurationSection propre = s.getConfigurationSection("retour");
            if (propre != null) {
                poser(p, ecran, propre, v, propre.getStringList("clic"));
            } else {
                ConfigurationSection r = menus.getConfigurationSection("retour");
                poser(p, ecran, r != null ? r : jar.getConfigurationSection("retour"), v, List.of("[accueil]"));
            }
        }
    }

    // ------------------------------------------------------------------ pages

    /** Les objets d'une page ; avec un palier, ceux dont « paliers » ne le contient pas sont sautés. */
    private void objets(Player p, Ecran ecran, ConfigurationSection objets, Valeurs v, int palier) {
        if (objets == null) {
            return;
        }
        for (String id : objets.getKeys(false)) {
            ConfigurationSection o = objets.getConfigurationSection(id);
            if (o == null) {
                continue;
            }
            List<Integer> paliers = o.getIntegerList("paliers");
            if (palier > 0 && !paliers.isEmpty() && !paliers.contains(palier)) {
                continue;
            }
            poser(p, ecran, o, v, o.getStringList("clic"));
        }
    }

    private void historique(Player p, Ecran ecran, ConfigurationSection s, Journal.Instantane i) {
        List<Integer> cases = cases(s, "cases");
        List<Base.LigneLue> lignes = i == null ? List.of() : i.lignes();
        ConfigurationSection l = s.getConfigurationSection("ligne");
        Textes t = plugin.textes();
        Sources sources = plugin.sources();
        for (int k = 0; k < lignes.size() && k < cases.size(); k++) {
            Base.LigneLue x = lignes.get(k);
            Sources.Source src = sources.get(x.source());
            boolean entree = x.montant() > 0;
            Valeurs v = Valeurs.vide();
            v.textes().put("montant", Montants.nombre(Math.abs(x.montant())));
            v.textes().put("source", src.nom());
            v.textes().put("nombre", String.valueOf(x.nombre()));
            v.textes().put("quand", t.quand(x.fin(), plugin.reglages().fuseau));
            v.textes().put("solde", Montants.nombre(x.solde()));
            String detail = x.detail();
            if (!detail.isEmpty() && src.id().equals(sources.envoi)) {
                detail = t.texte(entree ? "historique.recu-de" : "historique.envoye-a", "joueur", detail);
            }
            v.textes().put("detail", detail);
            v.conditions().put("detail", !detail.isEmpty());
            v.conditions().put("plusieurs", x.nombre() > 1);
            ItemStack it = new ItemStack(src.materiau());
            ItemMeta m = it.getItemMeta();
            m.displayName(Textes.objet(remplir(p, l == null ? "" : l.getString(entree ? "nom-entree" : "nom-sortie", ""), v)));
            m.lore(Textes.objets(lignes(p, l == null ? List.of() : l.getStringList("lore"), v)));
            m.addItemFlags(ItemFlag.values());
            it.setItemMeta(m);
            ecran.inventaire.setItem(cases.get(k), it);
        }
        Valeurs v = Valeurs.vide();
        if (lignes.isEmpty()) {
            poser(p, ecran, s.getConfigurationSection(i != null && i.horsLigne() ? "indisponible" : "vide"), v, List.of());
        }
        if (ecran.numero > 0) {
            poser(p, ecran, s.getConfigurationSection("precedent"), v, List.of("[precedent]"));
        }
        if (i != null && i.suite()) {
            poser(p, ecran, s.getConfigurationSection("suivant"), v, List.of("[suivant]"));
        }
        ConfigurationSection f = s.getConfigurationSection("filtre");
        if (f != null) {
            String etat = ecran.filtre > 0 ? "entrees" : ecran.filtre < 0 ? "sorties" : "tout";
            ConfigurationSection e = f.getConfigurationSection(etat);
            if (e != null) {
                poser(p, ecran, e, f.getInt("case", -1), v, List.of("[filtre]"));
            }
        }
    }

    /**
     * Choix du joueur à qui envoyer de l'argent : ceux à qui on en a déjà envoyé d'abord (connectés ou non), puis les joueurs
     * connectés que l'on voit, par ordre alphabétique. Un clic demande le montant.
     */
    private void envoyer(Player p, Ecran ecran, ConfigurationSection s, Valeurs v, List<String> recents) {
        List<Integer> cases = cases(s, "cases");
        Map<String, Player> enLigne = new HashMap<>();
        List<String> noms = new ArrayList<>();
        java.util.Set<String> recentsMin = new java.util.HashSet<>();
        for (String n : recents) {
            String k = n.toLowerCase(Locale.ROOT);
            if (!n.equalsIgnoreCase(p.getName()) && recentsMin.add(k)) {
                noms.add(n);
            }
        }
        List<Player> visibles = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (!o.equals(p) && p.canSee(o)) {
                visibles.add(o);
                enLigne.put(o.getName().toLowerCase(Locale.ROOT), o);
            }
        }
        visibles.sort(Comparator.comparing(o -> o.getName().toLowerCase(Locale.ROOT)));
        for (Player o : visibles) {
            if (!recentsMin.contains(o.getName().toLowerCase(Locale.ROOT))) {
                noms.add(o.getName());
            }
        }
        int parPage = Math.max(1, cases.size());
        int debut = ecran.numero * parPage;
        ConfigurationSection t = s.getConfigurationSection("joueur");
        for (int k = 0; debut + k < noms.size() && k < cases.size(); k++) {
            String nom = noms.get(debut + k);
            Player o = enLigne.get(nom.toLowerCase(Locale.ROOT));
            Valeurs x = Valeurs.vide();
            x.textes().put("joueur", o != null ? o.getName() : nom);
            x.conditions().put("en-ligne", o != null);
            x.conditions().put("recent", recentsMin.contains(nom.toLowerCase(Locale.ROOT)));
            ItemStack it = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta sm = (SkullMeta) it.getItemMeta();
            if (o != null) {
                sm.setPlayerProfile(o.getPlayerProfile());
            } else {
                org.bukkit.OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(nom);
                if (off != null) {
                    skin(sm, off.getUniqueId(), off.getName() != null ? off.getName() : nom);
                }
            }
            sm.displayName(Textes.objet(remplir(p, t == null ? "" : t.getString("nom", ""), x)));
            sm.lore(Textes.objets(lignes(p, t == null ? List.of() : t.getStringList("lore"), x)));
            sm.addItemFlags(ItemFlag.values());
            it.setItemMeta(sm);
            ecran.inventaire.setItem(cases.get(k), it);
            ecran.actions.put(cases.get(k), List.of("[payer] " + (o != null ? o.getName() : nom)));
        }
        if (noms.isEmpty()) {
            poser(p, ecran, s.getConfigurationSection("vide"), v, List.of());
        }
        if (ecran.numero > 0) {
            poser(p, ecran, s.getConfigurationSection("precedent"), v, List.of("[precedent]"));
        }
        if (debut + cases.size() < noms.size()) {
            poser(p, ecran, s.getConfigurationSection("suivant"), v, List.of("[suivant]"));
        }
        poser(p, ecran, s.getConfigurationSection("info"), v, List.of());
        poser(p, ecran, s.getConfigurationSection("ecrire"), v, List.of("[envoyer]"));
    }

    /**
     * Historique de la banque de l'île : une ligne par mouvement d'un joueur (réunis s'ils se suivent), une ligne par jour
     * et par source pour les ventes automatiques ; le bilan par source ; le filtre Tout / Membres / Ventes automatiques.
     */
    private void banque(Player p, Ecran ecran, ConfigurationSection s, Banque.Vue vue) {
        List<Integer> cases = cases(s, "cases");
        List<RegroupementBanque.Lue> lignes = vue == null ? List.of() : vue.lignes();
        ConfigurationSection l = s.getConfigurationSection("ligne");
        Textes t = plugin.textes();
        Sources sources = plugin.sources();
        java.time.ZoneId fuseau = plugin.reglages().fuseau;
        Map<UUID, String> noms = new HashMap<>();
        for (int k = 0; k < lignes.size() && k < cases.size(); k++) {
            RegroupementBanque.Lue x = lignes.get(k);
            Sources.Source src = sources.get(x.source());
            ConfigurationSection modele = l == null ? null : l.getConfigurationSection(x.source());
            if (modele == null && l != null) {
                modele = l.getConfigurationSection(x.auto() ? "auto" : "membre");
            }
            String nom = x.joueur() == null ? "" : noms.computeIfAbsent(x.joueur(), this::nom);
            Valeurs v = Valeurs.vide();
            v.textes().put("montant", Montants.nombre(x.montant()));
            v.textes().put("source", src.nom());
            v.textes().put("nombre", String.valueOf(x.nombre()));
            v.textes().put("quand", x.auto() ? t.quandJour(x.debut(), x.fin(), fuseau) : t.quand(x.fin(), fuseau));
            v.textes().put("joueur", nom);
            v.conditions().put("joueur", x.joueur() != null);
            v.conditions().put("entree", x.entree());
            v.conditions().put("plusieurs", x.nombre() > 1);
            v.conditions().put("entree-plusieurs", x.entree() && x.nombre() > 1);
            v.conditions().put("entree-un", x.entree() && x.nombre() <= 1);
            v.conditions().put("sortie-plusieurs", !x.entree() && x.nombre() > 1);
            v.conditions().put("sortie-un", !x.entree() && x.nombre() <= 1);
            String icone = modele == null ? "SOURCE" : modele.getString("icone", "SOURCE");
            ItemStack it;
            if ("TETE".equalsIgnoreCase(icone) && x.joueur() != null) {
                it = tete(x.joueur(), nom);
            } else if ("TETE".equalsIgnoreCase(icone) || "SOURCE".equalsIgnoreCase(icone)) {
                it = new ItemStack(src.materiau());
            } else {
                Material m = Material.matchMaterial(icone);
                it = new ItemStack(m != null && m.isItem() ? m : src.materiau());
            }
            ItemMeta m = it.getItemMeta();
            m.displayName(Textes.objet(remplir(p, l == null ? "" : l.getString(x.entree() ? "nom-entree" : "nom-sortie", ""), v)));
            m.lore(Textes.objets(lignes(p, modele == null ? List.of() : modele.getStringList("lore"), v)));
            m.addItemFlags(ItemFlag.values());
            it.setItemMeta(m);
            ecran.inventaire.setItem(cases.get(k), it);
            List<String> clic = modele == null ? List.of() : modele.getStringList("clic");
            if (!clic.isEmpty()) {
                ecran.actions.put(cases.get(k), clic);
            }
        }
        Valeurs v = Valeurs.vide();
        v.textes().put("joueur", p.getName());
        if (lignes.isEmpty()) {
            poser(p, ecran, s.getConfigurationSection(vue != null && vue.horsLigne() ? "indisponible" : "vide"), v, List.of());
        }
        if (ecran.numero > 0) {
            poser(p, ecran, s.getConfigurationSection("precedent"), v, List.of("[precedent]"));
        }
        if (vue != null && vue.suite()) {
            poser(p, ecran, s.getConfigurationSection("suivant"), v, List.of("[suivant]"));
        }
        ConfigurationSection f = s.getConfigurationSection("filtre");
        if (f != null) {
            ConfigurationSection e = f.getConfigurationSection(ecran.filtre == 1 ? "membres" : ecran.filtre == 2 ? "auto" : "tout");
            if (e != null) {
                poser(p, ecran, e, f.getInt("case", -1), v, List.of("[filtre]"));
            }
        }
        ConfigurationSection b = s.getConfigurationSection("bilan");
        if (b != null) {
            bilan(p, ecran, b, vue, v);
        }
    }

    /** Le bilan de la banque : la ligne {sources} de la description devient le bloc « source » de chaque source qui a bougé en 30 jours. */
    private void bilan(Player p, Ecran ecran, ConfigurationSection b, Banque.Vue vue, Valeurs v) {
        java.math.BigDecimal solde = ecran.ile == null || !plugin.ileDisponible() ? null : LienIle.solde(ecran.ile);
        v.textes().put("banque", Montants.nombre(solde == null ? 0 : solde.doubleValue()));
        Map<String, Base.Totaux> bilan = vue == null ? Map.of() : vue.bilan();
        List<Map.Entry<String, Base.Totaux>> liste = new ArrayList<>();
        for (Map.Entry<String, Base.Totaux> e : bilan.entrySet()) {
            if (e.getValue().gains[2] >= 0.01 || e.getValue().depenses[2] >= 0.01) {
                liste.add(e);
            }
        }
        liste.sort(Comparator.comparingDouble((Map.Entry<String, Base.Totaux> e) -> e.getValue().gains[2] + e.getValue().depenses[2]).reversed());
        v.conditions().put("sources", !liste.isEmpty());
        List<String> lore = new ArrayList<>();
        for (String brute : b.getStringList("lore")) {
            if (!brute.trim().equals("{sources}")) {
                lore.addAll(lignes(p, List.of(brute), v));
                continue;
            }
            for (Map.Entry<String, Base.Totaux> e : liste) {
                Base.Totaux x = e.getValue();
                Valeurs w = Valeurs.vide();
                w.textes().put("source", plugin.sources().get(e.getKey()).nom());
                String[] periodes = {"jour", "semaine", "mois"};
                for (int k = 0; k < 3; k++) {
                    w.textes().put("entrees-" + periodes[k], x.gains[k] >= 0.01 ? "+" + Montants.nombre(x.gains[k]) : "0");
                    w.textes().put("sorties-" + periodes[k], x.depenses[k] >= 0.01 ? "-" + Montants.nombre(x.depenses[k]) : "0");
                }
                w.conditions().put("entrees", x.gains[2] >= 0.01);
                w.conditions().put("sorties", x.depenses[2] >= 0.01);
                lore.addAll(lignes(p, b.getStringList("source"), w));
            }
        }
        ItemStack it = objet(p, b, v);
        ItemMeta m = it.getItemMeta();
        m.lore(Textes.objets(lore));
        it.setItemMeta(m);
        int place = b.getInt("case", -1);
        if (place >= 0 && place < ecran.inventaire.getSize()) {
            ecran.inventaire.setItem(place, it);
            ecran.actions.remove(place);
        }
    }

    /** Le pseudo d'un joueur : connecté, connu de SuperiorSkyblock2, ou déjà venu. */
    private String nom(UUID joueur) {
        Player en = Bukkit.getPlayer(joueur);
        if (en != null) {
            return en.getName();
        }
        String n = null;
        if (plugin.ileDisponible()) {
            try {
                n = LienIle.nom(joueur);
            } catch (RuntimeException e) {
                n = null;
            }
        }
        if (n == null) {
            n = Bukkit.getOfflinePlayer(joueur).getName();
        }
        return n == null ? "?" : n;
    }

    /** La tête d'un joueur, avec le skin que SHSkins connaît pour lui. */
    private ItemStack tete(UUID joueur, String nom) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta sm = (SkullMeta) it.getItemMeta();
        Player en = Bukkit.getPlayer(joueur);
        if (en != null) {
            sm.setPlayerProfile(en.getPlayerProfile());
        } else {
            skin(sm, joueur, nom);
        }
        it.setItemMeta(sm);
        return it;
    }

    private void skin(SkullMeta sm, UUID joueur, String nom) {
        if (plugin.skinsDisponibles()) {
            try {
                LienSkins.appliquer(sm, joueur, nom);
                return;
            } catch (RuntimeException | LinkageError e) {
                // sans skin connu : la tête par défaut
            }
        }
        sm.setPlayerProfile(Bukkit.createProfile(joueur, nom.equals("?") ? null : nom));
    }

    private void gains(Player p, Ecran ecran, ConfigurationSection s, Journal.Instantane i, Valeurs total) {
        boolean entrees = ecran.filtre >= 0;
        List<Integer> cases = cases(s, "cases");
        Map<String, Base.Totaux> totaux = i == null ? Map.of() : i.totaux();
        List<Map.Entry<String, Base.Totaux>> liste = new ArrayList<>();
        for (Map.Entry<String, Base.Totaux> e : totaux.entrySet()) {
            double[] d = entrees ? e.getValue().gains : e.getValue().depenses;
            if (d[2] > 0.004) {
                liste.add(e);
            }
        }
        liste.sort(Comparator.comparingDouble((Map.Entry<String, Base.Totaux> e) -> entrees ? e.getValue().gains[2] : e.getValue().depenses[2]).reversed());
        ConfigurationSection src = s.getConfigurationSection("source");
        Sources sources = plugin.sources();
        for (int k = 0; k < liste.size() && k < cases.size(); k++) {
            Base.Totaux tot = liste.get(k).getValue();
            Sources.Source so = sources.get(liste.get(k).getKey());
            double[] d = entrees ? tot.gains : tot.depenses;
            Valeurs v = Valeurs.vide();
            v.textes().put("source", so.nom());
            v.textes().put("jour", Montants.nombre(d[0]));
            v.textes().put("semaine", Montants.nombre(d[1]));
            v.textes().put("mois", Montants.nombre(d[2]));
            ItemStack it = new ItemStack(so.materiau());
            ItemMeta m = it.getItemMeta();
            m.displayName(Textes.objet(remplir(p, src == null ? "" : src.getString("nom", ""), v)));
            m.lore(Textes.objets(lignes(p, src == null ? List.of() : src.getStringList(entrees ? "lore-entrees" : "lore-sorties"), v)));
            m.addItemFlags(ItemFlag.values());
            it.setItemMeta(m);
            ecran.inventaire.setItem(cases.get(k), it);
        }
        if (liste.isEmpty()) {
            poser(p, ecran, s.getConfigurationSection(i != null && i.horsLigne() ? "indisponible" : "vide"), total, List.of());
        }
        poser(p, ecran, s.getConfigurationSection(entrees ? "total-entrees" : "total-sorties"), total, List.of());
        ConfigurationSection mode = s.getConfigurationSection("mode");
        if (mode != null) {
            ConfigurationSection e = mode.getConfigurationSection(entrees ? "entrees" : "sorties");
            if (e != null) {
                poser(p, ecran, e, mode.getInt("case", -1), total, List.of("[mode]"));
            }
        }
    }

    // ------------------------------------------------------------------ valeurs

    /** Les valeurs du joueur : solde, coffres, totaux du journal, 3 derniers mouvements. */
    private Valeurs valeursAccueil(Player p, Journal.Instantane i) {
        Valeurs v = Valeurs.vide();
        Map<String, String> t = v.textes();
        Map<String, Boolean> c = v.conditions();
        double solde = plugin.economie() == null ? 0 : plugin.economie().getBalance(p);
        t.put("solde", Montants.nombre(solde));
        t.put("joueur", p.getName());
        boolean ile = false;
        double banque = 0;
        UUID idIle = null;
        if (plugin.ileDisponible()) {
            idIle = LienIle.ile(p.getUniqueId());
            ile = idIle != null;
            java.math.BigDecimal x = idIle == null ? null : LienIle.solde(idIle);
            banque = x == null ? 0 : x.doubleValue();
        } else if (plugin.papi()) {
            Reglages r = plugin.reglages();
            String existe = LienPapi.remplir(p, r.ile).trim();
            ile = existe.equalsIgnoreCase("yes") || existe.equalsIgnoreCase("oui") || existe.equalsIgnoreCase("true");
            try {
                banque = Double.parseDouble(LienPapi.remplir(p, r.banque).trim().replace(',', '.'));
            } catch (NumberFormatException e) {
                banque = 0;
            }
        }
        t.put("banque", Montants.nombre(banque));
        c.put("ile", ile);
        int[] coffres = plugin.coffresDisponibles() ? LienCoffres.resume(p.getUniqueId()) : new int[2];
        t.put("coffres", String.valueOf(coffres[0]));
        t.put("vente", String.valueOf(coffres[1]));
        c.put("coffres", coffres[0] > 0);
        c.put("vente", coffres[1] > 0);
        Banque b = plugin.banque();
        if (b == null) {
            idIle = null;
        }
        double jour = idIle == null ? 0 : b.entreesDuJour(idIle, null);
        t.put("banque-jour", Montants.nombre(jour));
        c.put("banque-jour", jour >= 0.01);
        for (Sources.Source src : plugin.sources().toutes()) {
            double x = idIle == null ? 0 : b.entreesDuJour(idIle, src.id());
            t.put("banque-jour:" + src.id(), Montants.nombre(x));
            c.put("banque-jour:" + src.id(), x >= 0.01);
        }
        double[] gains = new double[3];
        double[] depenses = new double[3];
        if (i != null) {
            for (Map.Entry<String, Base.Totaux> e : i.totaux().entrySet()) {
                Base.Totaux x = e.getValue();
                String id = e.getKey();
                for (int k = 0; k < 3; k++) {
                    gains[k] += x.gains[k];
                    depenses[k] += x.depenses[k];
                }
                t.put("gains-jour:" + id, Montants.nombre(x.gains[0]));
                t.put("gains-semaine:" + id, Montants.nombre(x.gains[1]));
                t.put("gains-mois:" + id, Montants.nombre(x.gains[2]));
                c.put("gains-jour:" + id, x.gains[0] >= 0.01);
                c.put("gains-semaine:" + id, x.gains[1] >= 0.01);
            }
        }
        String[] noms = {"jour", "semaine", "mois"};
        for (int k = 0; k < 3; k++) {
            t.put("gains-" + noms[k], Montants.nombre(gains[k]));
            t.put("depenses-" + noms[k], Montants.nombre(depenses[k]));
            c.put("gains-" + noms[k], gains[k] >= 0.01);
            c.put("depenses-" + noms[k], depenses[k] >= 0.01);
        }
        Textes tx = plugin.textes();
        List<Base.LigneLue> derniers = i == null || i.lignes() == null ? List.of() : i.lignes();
        for (int k = 0; k < 3; k++) {
            if (k < derniers.size()) {
                Base.LigneLue x = derniers.get(k);
                boolean entree = x.montant() > 0;
                t.put("dernier-" + (k + 1), tx.texte(entree ? "menu.dernier-entree" : "menu.dernier-sortie",
                        "montant", Montants.nombre(Math.abs(x.montant())), "source", plugin.sources().get(x.source()).nom(),
                        "quand", tx.quand(x.fin(), plugin.reglages().fuseau)));
                c.put("dernier-" + (k + 1), true);
            } else {
                t.put("dernier-" + (k + 1), "");
                c.put("dernier-" + (k + 1), false);
            }
        }
        return v;
    }

    private int palier(Player p) {
        String brut = plugin.papi() ? LienPapi.remplir(p, plugin.reglages().palier) : "";
        try {
            return Math.max(1, (int) Double.parseDouble(brut.trim().replace(',', '.')));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    // ------------------------------------------------------------------ objets

    private void poser(Player p, Ecran ecran, ConfigurationSection o, Valeurs v, List<String> actions) {
        if (o != null) {
            poser(p, ecran, o, o.getInt("case", -1), v, actions);
        }
    }

    private void poser(Player p, Ecran ecran, ConfigurationSection o, int place, Valeurs v, List<String> actions) {
        if (o == null || place < 0 || place >= ecran.inventaire.getSize()) {
            return;
        }
        ecran.inventaire.setItem(place, objet(p, o, v));
        if (!actions.isEmpty()) {
            ecran.actions.put(place, actions);
        } else {
            ecran.actions.remove(place);
        }
    }

    private ItemStack objet(Player p, ConfigurationSection o, Valeurs v) {
        String icone = o.getString("icone", "PAPER");
        ItemStack it;
        if ("TETE_JOUEUR".equalsIgnoreCase(icone)) {
            it = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta sm = (SkullMeta) it.getItemMeta();
            sm.setPlayerProfile(p.getPlayerProfile());
            it.setItemMeta(sm);
        } else {
            Material m = Material.matchMaterial(icone);
            it = new ItemStack(m != null && m.isItem() ? m : Material.PAPER);
        }
        ItemMeta m = it.getItemMeta();
        m.displayName(Textes.objet(remplir(p, o.getString("nom", ""), v)));
        m.lore(Textes.objets(lignes(p, o.getStringList("lore"), v)));
        m.addItemFlags(ItemFlag.values());
        if (o.getBoolean("brillant", false)) {
            m.setEnchantmentGlintOverride(true);
        }
        it.setItemMeta(m);
        return it;
    }

    /** Les lignes d'une description, sans celles dont la condition [si:x] / [sinon:x] n'est pas remplie. */
    private List<String> lignes(Player p, List<String> brutes, Valeurs v) {
        List<String> out = new ArrayList<>(brutes.size());
        for (String l : brutes) {
            String ligne = l;
            Matcher m = CONDITION.matcher(ligne);
            if (m.find()) {
                boolean vrai = condition(p, m.group(2), v);
                if ("si".equals(m.group(1)) != vrai) {
                    continue;
                }
                ligne = ligne.substring(m.end());
            }
            out.add(remplir(p, ligne, v));
        }
        return out;
    }

    private boolean condition(Player p, String nom, Valeurs v) {
        if (nom.startsWith("%")) {
            if (!plugin.papi()) {
                return false;
            }
            String r = LienPapi.remplir(p, nom).trim();
            if (r.equalsIgnoreCase("yes") || r.equalsIgnoreCase("oui") || r.equalsIgnoreCase("true")) {
                return true;
            }
            return r.matches(".*[1-9].*") && !r.contains("%");
        }
        return v.conditions().getOrDefault(nom.toLowerCase(Locale.ROOT), false);
    }

    private String remplir(Player p, String texte, Valeurs v) {
        if (texte == null || texte.isEmpty()) {
            return "";
        }
        String t = texte;
        if (t.indexOf('{') >= 0) {
            Matcher m = VALEUR.matcher(t);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String cle = m.group(1);
                String r = v.textes().get(cle);
                if (r == null && cle.contains(":")) {
                    // une source sans mouvement : 0
                    r = "0";
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(r == null ? m.group() : r));
            }
            m.appendTail(sb);
            t = sb.toString();
        }
        if (t.indexOf('%') >= 0 && plugin.papi()) {
            t = LienPapi.remplir(p, t);
        }
        return t;
    }

    /** Une liste de cases : nombres et plages « 10-16 ». */
    static List<Integer> cases(ConfigurationSection s, String cle) {
        List<Integer> out = new ArrayList<>();
        for (Object o : s.getList(cle, List.of())) {
            String t = String.valueOf(o).trim();
            int tiret = t.indexOf('-', 1);
            try {
                if (tiret > 0) {
                    int a = Integer.parseInt(t.substring(0, tiret).trim());
                    int b = Integer.parseInt(t.substring(tiret + 1).trim());
                    for (int k = Math.min(a, b); k <= Math.max(a, b); k++) {
                        out.add(k);
                    }
                } else {
                    out.add(Integer.parseInt(t));
                }
            } catch (NumberFormatException ignored) {
                // case illisible : sautée
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ clics

    @EventHandler(priority = EventPriority.LOW)
    public void clic(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Ecran ecran)) {
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getView().getTopInventory()) {
            return;
        }
        List<String> actions = ecran.actions.get(e.getRawSlot());
        if (actions == null || actions.isEmpty()) {
            return;
        }
        long maintenant = System.currentTimeMillis();
        Long avant = derniersClics.put(p.getUniqueId(), maintenant);
        if (avant != null && maintenant - avant < 250) {
            return;
        }
        for (String a : actions) {
            agir(p, ecran, a.trim());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void glisser(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Ecran) {
            e.setCancelled(true);
        }
    }

    private void agir(Player p, Ecran ecran, String action) {
        Reglages r = plugin.reglages();
        String a = action.toLowerCase(Locale.ROOT);
        if (a.startsWith("[joueur]")) {
            String cmd = action.substring("[joueur]".length()).trim();
            p.closeInventory();
            r.sonClic.jouer(p);
            p.performCommand(cmd.replace("{joueur}", p.getName()));
        } else if (a.startsWith("[console]")) {
            String cmd = action.substring("[console]".length()).trim();
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{joueur}", p.getName()));
        } else if (a.startsWith("[page]")) {
            r.sonClic.jouer(p);
            ouvrir(p, action.substring("[page]".length()).trim(), 0, GAINS.equals(action.substring("[page]".length()).trim()) ? 1 : 0);
        } else if (a.equals("[accueil]")) {
            r.sonClic.jouer(p);
            ouvrir(p, ACCUEIL, 0, 0);
        } else if (a.equals("[precedent]")) {
            r.sonClic.jouer(p);
            ouvrir(p, ecran.page, Math.max(0, ecran.numero - 1), ecran.filtre);
        } else if (a.equals("[suivant]")) {
            r.sonClic.jouer(p);
            ouvrir(p, ecran.page, ecran.numero + 1, ecran.filtre);
        } else if (a.equals("[filtre]")) {
            r.sonClic.jouer(p);
            int suivant = BANQUE.equals(ecran.page) ? (ecran.filtre + 1) % 3 : ecran.filtre == 0 ? 1 : ecran.filtre > 0 ? -1 : 0;
            ouvrir(p, ecran.page, 0, suivant);
        } else if (a.equals("[mode]")) {
            r.sonClic.jouer(p);
            ouvrir(p, ecran.page, 0, ecran.filtre >= 0 ? -1 : 1);
        } else if (a.equals("[envoyer]")) {
            r.sonClic.jouer(p);
            plugin.envoi().ouvrir(p, null, "", "");
        } else if (a.startsWith("[payer]")) {
            r.sonClic.jouer(p);
            plugin.envoi().ouvrirMontant(p, action.substring("[payer]".length()).trim(), null, "");
        } else if (a.equals("[cheque]")) {
            r.sonClic.jouer(p);
            plugin.envoi().ouvrirCheque(p, null, "");
        } else if (a.equals("[fermer]")) {
            p.closeInventory();
        }
    }

    void depart(UUID joueur) {
        derniersClics.remove(joueur);
    }

    /** Ferme les menus de SHMoney encore ouverts (arrêt du plugin). */
    void fermerTout() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Ecran) {
                p.closeInventory();
            }
        }
    }
}
