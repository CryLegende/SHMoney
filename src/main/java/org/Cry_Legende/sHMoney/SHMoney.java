package org.Cry_Legende.sHMoney;

import net.milkbowl.vault.economy.Economy;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.FichierConfig;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;

public final class SHMoney extends JavaPlugin implements Listener {

    /** Boutons de /money <joueur> et leurs textes : le staff en ajoute et en retire, ceux du jar ne sont que des exemples. */
    private static final String[] CONTENUS_CONFIG = {"boutons-solde"};
    private static final String[] CONTENUS_MESSAGES = {"solde.boutons"};

    private volatile Reglages reglages;
    private volatile Textes textes;
    private volatile Sources sources;
    private Base base;
    private Journal journal;
    private Banque banque;
    private final Attribution attribution = new Attribution();
    private Menus menus;
    private Envoi envoi;
    private Fenetres fenetres;
    private ServiceDemandes demandes;
    private Muets muets;
    private LienDetails details;
    private Dialogues dialogues;
    private DialogBlindness aveuglement;
    private Economy economie;
    private volatile boolean papi;
    private volatile boolean coffres;
    private volatile boolean ile;
    private volatile boolean skins;
    private volatile boolean ignore;
    private volatile boolean banqueBranchee;
    private boolean essentials;

    @Override
    public void onEnable() {
        declarerPermissions();
        for (String f : FICHIERS) {
            if (!new File(getDataFolder(), f).exists()) {
                saveResource(f, false);
            }
        }
        YamlConfiguration config;
        try {
            config = charger("config.yml", CONTENUS_CONFIG);
            reglages = Reglages.lire(config);
        } catch (RuntimeException e) {
            getLogger().severe("Configuration invalide, plugin désactivé. " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        textes = ouDuJar("messages.yml", () -> new Textes(charger("messages.yml", CONTENUS_MESSAGES)), Textes::new);
        YamlConfiguration menusYaml = ouDuJar("menus.yml", () -> lire("menus.yml"), y -> y);
        sources = ouDuJar("sources.yml", this::lireSources, Sources::lire);
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        economie = rsp == null ? null : rsp.getProvider();
        if (economie == null) {
            getLogger().severe("Aucune économie Vault : plugin désactivé.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            base = new Base(Objects.requireNonNull(config.getConfigurationSection("base-de-donnees"), "section base-de-donnees absente"));
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Section base-de-donnees de config.yml invalide, plugin désactivé.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            base.verifier();
        } catch (SQLException e) {
            // /money et la confirmation de /pay marchent sans elle ; le journal garde ses lignes et les écrit dès qu'elle répond
            getLogger().severe("Base de données injoignable, l'historique attend qu'elle réponde (" + e.getMessage() + ").");
        }
        attribution.ignorer(reglages.pluginsIgnores);
        journal = new Journal(this, base);
        journal.demarrer();
        banque = new Banque(this, base, journal.fil());
        banque.demarrer();

        PluginManager pm = getServer().getPluginManager();
        details = new LienDetails(this);
        muets = new Muets(this);
        essentials = LienEssentials.brancher(this);
        liens();
        brancherBanque();
        details.brancher();
        aveuglement = new DialogBlindness(this, reglages.aveugler);
        dialogues = new Dialogues(this, aveuglement);
        envoi = new Envoi(this);
        fenetres = new Fenetres(this);
        demandes = new ServiceDemandes(this);
        menus = new Menus(this, menusYaml);
        pm.registerEvents(dialogues, this);
        pm.registerEvents(envoi, this);
        pm.registerEvents(menus, this);
        pm.registerEvents(this, this);

        Commandes commandes = new Commandes(this);
        for (String nom : List.of("money", "bal", "shmoney")) {
            PluginCommand c = Objects.requireNonNull(getCommand(nom));
            c.setExecutor(commandes);
            c.setTabCompleter(commandes);
        }
        Command money = getServer().getCommandMap().getCommand("money");
        if (!(money instanceof PluginCommand pc) || pc.getPlugin() != this) {
            getLogger().warning("/money est pris par un autre plugin : le menu s'ouvre seulement avec /shmoney:money.");
        }
        List<String> relies = new ArrayList<>();
        if (papi) {
            relies.add("PlaceholderAPI");
        }
        if (coffres) {
            relies.add("SHCoffres");
        }
        if (skins) {
            relies.add("SHSkins");
        }
        if (ignore) {
            relies.add("SHIgnore");
        }
        getLogger().info((essentials ? "Journal branché sur EssentialsX." : "EssentialsX absent : journal coupé.")
                + (banqueBranchee ? " Historique des banques d'île branché sur SuperiorSkyblock2."
                : ile ? " SuperiorSkyblock2 sans l'événement des transactions de banque : historique des banques coupé."
                : " SuperiorSkyblock2 absent : historique des banques coupé.")
                + (relies.isEmpty() ? "" : " Relié à " + String.join(", ", relies) + "."));
    }

    /**
     * Écoute les banques d'île si SuperiorSkyblock2 a l'événement des transactions, puis reprend l'ancien historique (une
     * seule fois, hors du fil principal) une fois le serveur lancé.
     */
    private void brancherBanque() {
        if (banqueBranchee || !ile) {
            return;
        }
        long debut = System.currentTimeMillis();
        banque.debutEcoute(debut);
        banqueBranchee = LienIle.brancher(this, banque);
        banque.branchee(banqueBranchee);
        if (banqueBranchee) {
            Bukkit.getScheduler().runTaskLater(this, () -> banque.reprendre(debut,
                    (avant, depuis) -> LienIle.anciens(sources, avant, depuis)), 200L);
        }
    }

    @Override
    public void onDisable() {
        if (menus != null) {
            menus.fermerTout();
        }
        if (papi) {
            try {
                LienPapi.retirer();
            } catch (LinkageError e) {
                // PlaceholderAPI déjà parti
            }
        }
        if (banque != null) {
            banque.arreter();
        }
        if (journal != null) {
            journal.arreter();
        }
        if (base != null) {
            base.fermer();
        }
        if (dialogues != null) {
            dialogues.vider();
        }
        if (aveuglement != null) {
            aveuglement.shutdown();
        }
    }

    /** Les plugins facultatifs, revus quand un plugin démarre ou s'arrête. */
    private void liens() {
        PluginManager pm = getServer().getPluginManager();
        papi = pm.isPluginEnabled("PlaceholderAPI");
        if (papi && base != null) {
            try {
                LienPapi.enregistrer(this);
            } catch (LinkageError e) {
                getLogger().warning("PlaceholderAPI sans expansions : placeholders %shmoney_...% absents (" + e + ").");
            }
        }
        boolean i;
        try {
            i = LienIle.present(pm);
        } catch (LinkageError e) {
            i = false;
        }
        ile = i;
        skins = pm.isPluginEnabled("SHSkins");
        ignore = pm.isPluginEnabled("SHIgnore");
        muets.brancher();
        boolean c = false;
        if (pm.isPluginEnabled("SHCoffres")) {
            try {
                c = LienCoffres.disponible();
            } catch (LinkageError e) {
                c = false;
            }
        }
        coffres = c;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void commande(PlayerCommandPreprocessEvent e) {
        attribution.commande(e.getPlayer().getUniqueId(), e.getMessage());
    }

    /** /is bank logs et les autres commandes de banque.commandes ouvrent l'historique de la banque de l'île de SHMoney. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void historiqueBanque(PlayerCommandPreprocessEvent e) {
        java.util.Set<String> commandes = reglages.banqueCommandes;
        // sans l'écoute des banques (SuperiorSkyblock2 sans son événement), son propre historique reste ouvert
        if (commandes.isEmpty() || menus == null || !banqueBranchee) {
            return;
        }
        String c = Reglages.commande(e.getMessage());
        int espace = c.indexOf(' ');
        int deuxPoints = c.indexOf(':');
        if (deuxPoints > 0 && (espace < 0 || deuxPoints < espace)) {
            c = c.substring(deuxPoints + 1);
        }
        if (!commandes.contains(c)) {
            return;
        }
        e.setCancelled(true);
        org.bukkit.entity.Player p = e.getPlayer();
        if (!p.hasPermission("shmoney.use")) {
            textes.envoyer(p, "commande.permission");
            return;
        }
        menus.ouvrir(p, Menus.BANQUE, 0, 0);
    }

    /** Joueurs nommés un par un dans l'avis des envois reçus hors ligne ; les suivants tiennent sur une ligne. */
    private static final int ABSENCE_LIGNES = 8;

    /** L'argent reçu par /pay pendant l'absence de chaque joueur connecté : lu à sa connexion, gardé jusqu'à son départ. */
    private final Map<UUID, EnvoisRecus> recus = new ConcurrentHashMap<>();

    /** Ce que ce joueur a reçu pendant son absence, en une ligne courte ; vide s'il n'y a rien (%shmoney_absence%). */
    String absence(UUID joueur) {
        EnvoisRecus r = recus.get(joueur);
        if (r == null) {
            return "";
        }
        journal.absenceMontree(joueur, r);
        return r.ligne(textes);
    }

    /**
     * À la connexion : l'argent envoyé par /pay pendant l'absence du joueur, lu hors du fil principal. Avec
     * absence.message, il s'écrit dans le chat après les messages d'arrivée, un joueur par ligne.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void arrivee(PlayerJoinEvent e) {
        org.bukkit.entity.Player p = e.getPlayer();
        recus.remove(p.getUniqueId());
        journal.absences(p.getUniqueId()).thenAccept(lus -> {
            if (lus.isEmpty() || !present(p)) {
                return;
            }
            EnvoisRecus envois = EnvoisRecus.de(lus);
            recus.put(p.getUniqueId(), envois);
            if (!reglages.absenceMessage) {
                return;
            }
            Map<String, Double> parJoueur = envois.parJoueur();
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (!present(p)) {
                    return;
                }
                journal.absenceMontree(p.getUniqueId(), envois);
                Textes t = textes;
                t.envoyer(p, "envoi.absence.titre");
                int n = 0;
                double reste = 0;
                int autres = 0;
                for (var x : parJoueur.entrySet()) {
                    if (n++ < ABSENCE_LIGNES || parJoueur.size() == ABSENCE_LIGNES + 1) {
                        t.envoyer(p, "envoi.absence.ligne", "joueur", x.getKey(), "montant", Montants.nombre(x.getValue()));
                    } else {
                        reste += x.getValue();
                        autres++;
                    }
                }
                if (autres > 0) {
                    t.envoyer(p, "envoi.absence.autres", "nombre", String.valueOf(autres), "montant", Montants.nombre(reste));
                }
            }, 60L);
        });
    }

    /** Vrai si c'est bien la connexion en cours : un joueur reparti puis revenu pendant une attente a un autre objet. */
    static boolean present(org.bukkit.entity.Player p) {
        return Bukkit.getPlayer(p.getUniqueId()) == p;
    }

    @EventHandler
    public void depart(PlayerQuitEvent e) {
        recus.remove(e.getPlayer().getUniqueId());
        attribution.depart(e.getPlayer().getUniqueId());
        menus.depart(e.getPlayer().getUniqueId());
        demandes.depart(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void pluginDemarre(PluginEnableEvent e) {
        attribution.oublierChargeurs();
        liens();
        if (e.getPlugin().getName().equals("SuperiorSkyblock2")) {
            brancherBanque();
        }
        if (details.concerne(e.getPlugin().getName())) {
            details.brancher();
        }
    }

    @EventHandler
    public void pluginArrete(PluginDisableEvent e) {
        if (e.getPlugin() != this) {
            attribution.oublierChargeurs();
            if (e.getPlugin().getName().equals("SuperiorSkyblock2")) {
                banqueBranchee = false;
                banque.branchee(false);
            }
            boolean vendeur = details.concerne(e.getPlugin().getName());
            Bukkit.getScheduler().runTask(this, () -> {
                liens();
                if (vendeur) {
                    details.brancher();
                }
            });
        }
    }

    void recharger(CommandSender sender) {
        String fichier = "config.yml";
        try {
            Reglages r = Reglages.lire(charger("config.yml", CONTENUS_CONFIG));
            fichier = "messages.yml";
            Textes t = new Textes(charger("messages.yml", CONTENUS_MESSAGES));
            fichier = "menus.yml";
            YamlConfiguration m = lire("menus.yml");
            fichier = "sources.yml";
            Sources s = lireSources();
            reglages = r;
            textes = t;
            sources = s;
            menus.recharger(m);
            attribution.ignorer(r.pluginsIgnores);
            aveuglement.setEnabled(r.aveugler);
            liens();
            details.brancher();
            textes.envoyer(sender, "admin.reload-ok");
        } catch (RuntimeException e) {
            String message = String.valueOf(e.getMessage());
            int ligne = message.indexOf('\n');
            textes.envoyer(sender, "admin.reload-erreur", "fichier", fichier, "erreur", ligne < 0 ? message : message.substring(0, ligne));
        }
    }

    private Sources lireSources() {
        Sources s = Sources.lire(charger("sources.yml", Sources.CONTENUS));
        s.verifierIcones();
        return s;
    }

    /**
     * Au démarrage, un fichier mal écrit ne ferme pas /money pour la journée : celui du jar sert en attendant et la console
     * dit lequel corriger. Le fichier du serveur n'est pas touché.
     */
    private <T> T ouDuJar(String nom, Supplier<T> duServeur, Function<YamlConfiguration, T> duJar) {
        try {
            return duServeur.get();
        } catch (RuntimeException e) {
            getLogger().severe(e.getMessage() + " Le fichier livré avec le plugin sert en attendant : corrigez, puis /shmoney reload.");
        }
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = Objects.requireNonNull(getResource(nom), nom)) {
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException(nom + " du jar illisible", e);
        }
        return duJar.apply(y);
    }

    private YamlConfiguration lire(String nom) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(new File(getDataFolder(), nom));
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalArgumentException(nom + " illisible : " + e.getMessage(), e);
        }
        return y;
    }

    /**
     * Fichier de réglages : créé depuis le jar s'il manque, complété des options nouvelles du jar, avec les valeurs du jar
     * par défaut (clé absente = valeur du jar).
     */
    private YamlConfiguration charger(String nom, String... contenus) {
        try {
            return FichierConfig.charger(this, nom, contenus);
        } catch (IOException | InvalidConfigurationException e) {
            Throwable c = e instanceof InvalidConfigurationException && e.getCause() != null ? e.getCause() : e;
            throw new IllegalArgumentException(nom + " illisible : " + c.getMessage(), e);
        }
    }

    /** Un premier chargement à chaud ne déclare pas les permissions de plugin.yml : elles le sont ici. */
    private void declarerPermissions() {
        PluginManager pm = getServer().getPluginManager();
        for (Permission p : getPluginMeta().getPermissions()) {
            if (pm.getPermission(p.getName()) == null) {
                pm.addPermission(p);
            }
        }
    }

    Reglages reglages() {
        return reglages;
    }

    Textes textes() {
        return textes;
    }

    Sources sources() {
        return sources;
    }

    Journal journal() {
        return journal;
    }

    Banque banque() {
        return banque;
    }

    boolean ileDisponible() {
        return ile;
    }

    boolean skinsDisponibles() {
        return skins;
    }

    boolean banqueBranchee() {
        return banqueBranchee;
    }

    Attribution attribution() {
        return attribution;
    }

    Menus menus() {
        return menus;
    }

    Envoi envoi() {
        return envoi;
    }

    Dialogues dialogues() {
        return dialogues;
    }

    Fenetres fenetres() {
        return fenetres;
    }

    ServiceDemandes demandes() {
        return demandes;
    }

    Muets muets() {
        return muets;
    }

    LienDetails details() {
        return details;
    }

    /** Vrai si « lecteur » ignore « auteur » (SHIgnore) : ni petit mot ni demande de sa part. */
    boolean ignore(UUID lecteur, org.bukkit.entity.Player auteur) {
        return ignore && LienIgnore.ignore(lecteur, auteur);
    }

    /** Vrai si « auteur » a lui-même mis « cible » dans sa liste. */
    boolean aIgnore(org.bukkit.entity.Player auteur, UUID cible) {
        return ignore && LienIgnore.aIgnore(auteur, cible);
    }

    Economy economie() {
        return economie;
    }

    boolean papi() {
        return papi;
    }

    boolean coffresDisponibles() {
        return coffres;
    }

    boolean essentialsBranche() {
        return essentials;
    }
}
