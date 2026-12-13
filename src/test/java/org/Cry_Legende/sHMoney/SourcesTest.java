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
    }

    @Test
    void menusDuJar() {
        YamlConfiguration m = fichier("menus.yml");
        for (String page : List.of(Menus.ACCUEIL, Menus.HISTORIQUE, Menus.GAINS, Menus.GAGNER, Menus.MONNAIES)) {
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
    }

    @Test
    void configEtMessagesDuJar() {
        Reglages r = Reglages.lire(fichier("config.yml"));
        assertEquals(0, r.seuilConfirmation.compareTo(new java.math.BigDecimal("1000000")));
        assertTrue(r.commandesEnvoi.contains("pay"));
        YamlConfiguration msg = fichier("messages.yml");
        for (String cle : List.of("solde.autre", "envoi.confirmer", "recolte.ok", "temps.minutes", "admin.statut", "cheque.commande")) {
            assertTrue(msg.getString(cle) != null, cle);
        }
    }
}
