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
        assertEquals("boutique", s.source("ShopGUIPlus", null));
        assertEquals("boutique", s.source("shopguiplus", null), "la casse des noms ne compte pas");
        assertEquals("boutique", s.source("SHShop", List.of("org.Cry_Legende.sHShop.boutique.Ventes")));
        assertEquals("baton", s.source("SHShop", List.of("org.Cry_Legende.sHShop.boutique.Economie",
                "org.Cry_Legende.sHShop.batons.Batons")));
        assertEquals("coffres", s.source("SHCoffres", null));
        assertEquals("banque", s.source("SuperiorSkyblock2", List.of(
                "com.bgsoftware.superiorskyblock.external.economy.EconomyProvider_Vault",
                "com.bgsoftware.superiorskyblock.island.bank.SIslandBank")));
        assertEquals("ile", s.source("SuperiorSkyblock2", List.of("com.bgsoftware.superiorskyblock.module.upgrades.commands.CmdUpgrade")));
        assertTrue(s.reglesDeClasse("SuperiorSkyblock2"));
        assertFalse(s.reglesDeClasse("ShopGUIPlus"));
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
        assertEquals(28, Menus.cases(m.getConfigurationSection(Menus.GAINS), "cases").size());
        ConfigurationSection b = m.getConfigurationSection(Menus.BANQUE);
        assertEquals(36, Menus.cases(b, "cases").size());
        assertEquals(9, Menus.cases(b, "accent").size());
        for (String c : List.of("bilan", "precedent", "suivant", "filtre", "retour", "vide")) {
            assertTrue(b.getInt(c + ".case", -1) >= 0, "banque." + c);
        }
        assertEquals(40, b.getInt("bilan.case"));
        for (String modele : List.of("membre", "casino", "staff", "shops", "auto")) {
            assertFalse(b.getStringList("ligne." + modele + ".lore").isEmpty(), "banque.ligne." + modele);
        }
        assertEquals(List.of("[joueur] ventes"), b.getStringList("ligne.shops.clic"));
        assertTrue(b.getStringList("bilan.lore").contains("{sources}"));
        String texte = java.nio.file.Files.readString(new File("src/main/resources/menus.yml").toPath());
        assertFalse(texte.contains("attente") || texte.contains("[recolter]"), "plus d'argent en attente dans les coffres");
    }

    @Test
    void configEtMessagesDuJar() {
        Reglages r = Reglages.lire(fichier("config.yml"));
        assertEquals(0, r.seuilConfirmation.compareTo(new java.math.BigDecimal("1000000")));
        assertTrue(r.commandesEnvoi.contains("pay"));
        YamlConfiguration msg = fichier("messages.yml");
        assertEquals(90, r.banqueGarderJours);
        assertEquals(600_000L, r.banqueFusionMs);
        assertEquals(java.util.Set.of("membre", "casino", "staff"), r.banqueParJoueur);
        assertTrue(r.banqueCommandes.contains("is bank logs"));
        assertEquals("is bank logs", Reglages.commande("/IS  bank   Logs "));
        assertEquals("banque", r.banqueMotMoney);
        for (String cle : List.of("solde.autre", "envoi.confirmer", "banque.sans-ile", "banque.sans-limite", "temps.minutes",
                "temps.jour-aujourdhui", "temps.jour-hier", "temps.jour-date", "admin.statut", "admin.statut-banque", "cheque.commande")) {
            assertTrue(msg.getString(cle) != null, cle);
        }
    }
}
