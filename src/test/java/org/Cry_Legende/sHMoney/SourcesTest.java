package org.Cry_Legende.sHMoney;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Les fichiers livrés dans le jar se lisent et donnent les bonnes sources. */
class SourcesTest {

    private static YamlConfiguration fichier(String nom) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + nom));
    }

    @Test
    void sourcesDuJar() {
        Sources s = Sources.lire(fichier("sources.yml"));
        assertEquals("hdv", s.source("SHAuctions", null));
        assertEquals("hdv", s.source("shauctions", null), "la casse des noms ne compte pas");
        assertEquals("boutique", s.source("SHShop", List.of("org.Cry_Legende.sHShop.boutique.Ventes")));
        assertEquals("baton", s.source("SHShop", List.of("org.Cry_Legende.sHShop.boutique.Economie",
                "org.Cry_Legende.sHShop.batons.Batons")));
        assertEquals("coffres", s.source("SHCoffres", null));
        assertEquals("banque", s.source("SuperiorSkyblock2", List.of(
                "com.bgsoftware.superiorskyblock.external.economy.EconomyProvider_Vault",
                "com.bgsoftware.superiorskyblock.island.bank.SIslandBank")));
        assertEquals("ile", s.source("SuperiorSkyblock2", List.of("com.bgsoftware.superiorskyblock.module.upgrades.commands.CmdUpgrade")));
        assertTrue(s.reglesDeClasse("SuperiorSkyblock2"));
        assertFalse(s.reglesDeClasse("SHAuctions"));
        assertEquals("afk", s.source("SHPlaytime", List.of("org.Cry_Legende.sHPlaytime.tempsafk.Gains")));
        assertEquals("afk-revente", s.source("SHPlaytime", List.of("org.Cry_Legende.sHPlaytime.tempsafk.Revente")));
        assertEquals("autre", s.source("PluginInconnu", null));
        assertFalse(s.connu("PluginInconnu"));
        assertEquals("staff", s.staff);
        assertEquals("envoi", s.envoi);
        assertEquals("serveur", s.sansPlugin);
        assertTrue(s.get("menus").detailMenu());
        // banques d'île
        assertEquals("membre", s.banqueMembre);
        assertEquals("staff", s.banqueCommande);
        assertEquals("coffres", s.banqueAncien);
        assertEquals("casino", s.source("SHCasino", null));
        assertEquals("shops", s.source("SHShopJoueur", null));
        assertTrue(s.reglesDeClasse("SHCoffres"));
        assertEquals("coffres-reprise", s.source("SHCoffres", List.of("org.Cry_Legende.sHCoffres.LienIle",
                "org.Cry_Legende.sHCoffres.Reprise")));
        assertEquals("coffres", s.source("SHCoffres", List.of("org.Cry_Legende.sHCoffres.VenteAuto")));
        assertEquals("PLAYER_HEAD", s.get("membre").icone());
        assertEquals("SUNFLOWER", s.get("coffres-reprise").icone());
    }

    /** Un fichier du serveur plus ancien que le jar : les sources qui lui manquent viennent du jar, en mémoire seulement. */
    @Test
    void sourcesNouvellesPriseDuJar() throws Exception {
        YamlConfiguration serveur = new YamlConfiguration();
        serveur.loadFromString("""
                sources:
                  coffres:
                    nom: "Coffres du serveur"
                    icone: CHEST
                  staff:
                    nom: "Staff"
                    icone: COMMAND_BLOCK
                  serveur:
                    nom: "Serveur"
                    icone: COMPASS
                  autre:
                    nom: "Autre"
                    icone: PAPER
                  envoi:
                    nom: "Envoi"
                    icone: PAPER
                  boutique:
                    nom: "Boutique"
                    icone: EMERALD
                regles:
                  SHCoffres: coffres
                """);
        serveur.setDefaults(fichier("sources.yml"));
        Sources s = Sources.lire(serveur);
        assertEquals("Coffres du serveur", s.get("coffres").nom(), "le texte du serveur reste");
        assertEquals("Membre de l'île", s.get("membre").nom());
        assertEquals("membre", s.banqueMembre);
        assertEquals("autre", s.source("SHCasino", null), "les règles restent celles du serveur");
    }

    @Test
    void menusDuJar() throws Exception {
        YamlConfiguration m = fichier("menus.yml");
        for (String page : List.of(Menus.ACCUEIL, Menus.HISTORIQUE, Menus.GAINS, Menus.GAGNER, Menus.MONNAIES, Menus.BANQUE)) {
            ConfigurationSection s = m.getConfigurationSection(page);
            assertTrue(s != null, "page " + page);
            int taille = s.getInt("lignes", 6) * 9;
            ConfigurationSection objets = s.getConfigurationSection("objets");
            if (objets != null) {
                for (String id : objets.getKeys(false)) {
                    int c = objets.getInt(id + ".case", -1);
                    assertTrue(c >= 0 && c < taille, page + "." + id + " : case " + c);
                }
            }
        }
        assertEquals(45, Menus.cases(m.getConfigurationSection(Menus.HISTORIQUE), "cases").size());
        // une ligne garde MAX objets et, au-delà, une entrée qui réunit les autres : tout tient dans la page
        assertEquals(Objets.MAX + 1, Menus.cases(m.getConfigurationSection(Menus.DETAIL), "cases").size());
        for (String cle : List.of("historique.source", "historique.filtre", "sources.toutes", "sources.retour", "detail.resume",
                "detail.retour", "detail.vide", "demander.info", "demander.ecrire", "demander.vide")) {
            int c = m.getInt(cle + ".case", -1);
            assertTrue(c >= 0 && c < 54, cle);
        }
        assertEquals(28, Menus.cases(m.getConfigurationSection(Menus.GAINS), "cases").size());
        ConfigurationSection b = m.getConfigurationSection(Menus.BANQUE);
        assertEquals(36, Menus.cases(b, "cases").size());
        assertEquals(9, Menus.cases(b, "accent").size());
        for (String c : List.of("bilan", "precedent", "suivant", "filtre", "retour", "vide")) {
            assertTrue(b.getInt(c + ".case", -1) >= 0, "banque." + c);
        }
        assertEquals(40, b.getInt("bilan.case"));
        for (String modele : List.of("membre", "casino", "staff", "ameliorations", "shops", "auto")) {
            assertFalse(b.getStringList("ligne." + modele + ".lore").isEmpty(), "banque.ligne." + modele);
        }
        assertEquals(List.of("[joueur] ventes"), b.getStringList("ligne.shops.clic"));
        assertTrue(b.getStringList("bilan.lore").contains("{sources}"));
        String texte = java.nio.file.Files.readString(new File("src/main/resources/menus.yml").toPath());
        assertFalse(texte.contains("attente") || texte.contains("[recolter]"), "plus d'argent en attente dans les coffres");
    }

    @Test
    void fautesDeMenusDites() throws Exception {
        java.util.function.Predicate<String> objet = n -> org.bukkit.Material.matchMaterial(n) != null;
        assertEquals(List.of(), Menus.fautes(fichier("menus.yml"), objet), "le fichier livré n'en a aucune");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("""
                bordure: VITRE_NOIRE
                accueil:
                  objets:
                    vendre:
                      icone: HOPER
                      clic:
                        - "[jouer] vendre"
                        - "[Joueur] vendre"
                        - "vendre"
                    tete:
                      icone: tete_joueur
                """);
        List<String> fautes = Menus.fautes(y, objet);
        assertEquals(4, fautes.size(), fautes.toString());
        assertTrue(fautes.get(0).contains("bordure") && fautes.get(1).contains("HOPER") && fautes.get(2).contains("[jouer]"), fautes.toString());
    }

    @Test
    void configEtMessagesDuJar() {
        Reglages r = Reglages.lire(fichier("config.yml"));
        assertEquals(0, r.seuilConfirmation.compareTo(new java.math.BigDecimal("1000000")));
        assertTrue(r.commandesEnvoi.contains("pay"));
        YamlConfiguration msg = fichier("messages.yml");
        assertEquals(90, r.banqueGarderJours);
        assertEquals(600_000L, r.banqueFusionMs);
        assertEquals(java.util.Set.of("membre", "casino", "staff", "ameliorations"), r.banqueParJoueur);
        Sources s = Sources.lire(fichier("sources.yml"));
        for (String source : r.banqueParJoueur) {
            assertEquals(source, s.get(source).id());
            assertFalse(s.get(source).icone().equals("PAPER"), source + " : absente de sources.yml");
        }
        assertTrue(r.banqueCommandes.contains("is bank logs"));
        assertEquals("is bank logs", Reglages.commande("/IS  bank   Logs "));
        assertEquals("banque", r.banqueMotMoney);
        for (String cle : List.of("solde.autre", "envoi.confirmer", "banque.sans-ile", "banque.sans-limite", "temps.minutes",
                "temps.jour-aujourdhui", "temps.jour-hier", "temps.jour-date", "admin.statut", "admin.statut-banque")) {
            assertTrue(msg.getString(cle) != null, cle);
        }
        assertEquals(40, r.motLongueur);
        assertEquals(120_000L, r.demandeMs);
        assertEquals(List.of("payer", "echanger"), r.boutonsSolde.stream().map(Reglages.Bouton::id).toList());
        for (Reglages.Bouton b : r.boutonsSolde) {
            assertTrue(msg.getString("solde.boutons." + b.id()) != null, b.id());
        }
        assertEquals("", r.boutonsSolde.get(1).permissionAbsent(), "pas d'échange avec un joueur absent");
        // les fenêtres : mêmes textes pour un envoi et une demande
        for (String genre : List.of("envoi", "demande")) {
            for (String cle : List.of("dialogue.lignes", "dialogue.valider", "dialogue.annuler", "dialogue-montant.lignes", "sans-dialogue",
                    "sans-dialogue-joueur", "erreur-soi-meme")) {
                assertTrue(msg.get(genre + "." + cle) != null, genre + "." + cle);
            }
        }
    }

    /** Chaque clé écrite dans le code existe dans messages.yml ou config.yml. */
    @Test
    void clesDuCode() throws Exception {
        YamlConfiguration msg = fichier("messages.yml");
        YamlConfiguration config = fichier("config.yml");
        java.util.regex.Pattern cle = java.util.regex.Pattern.compile(
                "\"((?:commande|solde|mot|envoi|demande|dialogue|banque|historique|menu|temps|admin|absence|sons|journal)\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)*)\"");
        int n = 0;
        for (File f : java.util.Objects.requireNonNull(new File("src/main/java/org/Cry_Legende/sHMoney").listFiles((d, x) -> x.endsWith(".java")))) {
            java.util.regex.Matcher m = cle.matcher(java.nio.file.Files.readString(f.toPath()));
            while (m.find()) {
                n++;
                assertTrue(msg.get(m.group(1)) != null || config.get(m.group(1)) != null, f.getName() + " : " + m.group(1));
            }
        }
        assertTrue(n > 60, n + " clés");
    }

    @Test
    void detailDesVentes() {
        Sources s = Sources.lire(fichier("sources.yml"));
        assertTrue(s.aDetails("SHShop"));
        assertTrue(s.aDetails("shauctions"));
        assertFalse(s.aDetails("SHCoffres"));
        assertFalse(s.aDetails(""));
        assertTrue(s.sourceAvecDetails("boutique"));
        assertFalse(s.sourceAvecDetails("mobs"));
        assertEquals(4, s.details.size());
        LienDetails.Regle vente = s.details.get(0);
        assertTrue(vente.entree());
        assertEquals("getQuantite", vente.quantite());
        assertEquals("", s.details.get(2).quantite(), "sans quantite : celle de l'objet");
        assertFalse(s.details.get(3).entree());
        for (LienDetails.Regle r : s.details) {
            assertTrue(s.connu(r.plugin()), r.plugin());
        }
    }

    @Test
    void detailMalEcrit() throws Exception {
        YamlConfiguration y = fichier("sources.yml");
        y.set("details.evenements", List.of(java.util.Map.of("plugin", "SHShop", "evenement", "x.Y", "sens", "les deux", "joueur", "a",
                "objet", "b", "montant", "c")));
        IllegalArgumentException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> Sources.lire(y));
        assertTrue(e.getMessage().contains("sens"), e.getMessage());
    }
}
