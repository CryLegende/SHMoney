package org.Cry_Legende.sHMoney;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SaisieTest {

    private static final BigDecimal MAX = new BigDecimal("100000000000");

    /** « /pay Bruno <suite> », comme tapé. */
    private static Saisie lire(String suite) {
        return Saisie.lire(("pay Bruno " + suite).trim().split("\\s+"), 2, "confirmer", MAX);
    }

    private static void ok(String suite, String montant, String mot, boolean confirme) {
        Saisie s = lire(suite);
        assertEquals(Saisie.Etat.OK, s.etat(), suite);
        assertEquals(0, new BigDecimal(montant).compareTo(s.montant()), suite + " -> " + s.montant());
        assertEquals(mot, s.mot(), suite);
        assertEquals(confirme, s.confirme(), suite);
    }

    private static void etat(Saisie.Etat attendu, String suite) {
        assertEquals(attendu, lire(suite).etat(), suite);
    }

    @Test
    void montantSeul() {
        ok("500", "500", "", false);
        ok("50k", "50000", "", false);
        ok("1,5M", "1500000", "", false);
        ok("50.000.000", "50000000", "", false);
        ok("500 confirmer", "500", "", true);
        ok("2000000 CONFIRMER", "2000000", "", true);
    }

    @Test
    void montantEcritAvecDesEspaces() {
        ok("1 500", "1500", "", false);
        ok("1 500 000", "1500000", "", false);
        ok("1 500,50", "1500.5", "", false);
        ok("50 k", "50000", "", false);
        ok("1,5 M", "1500000", "", false);
        ok("1 500 k", "1500000", "", false);
        ok("2 md confirmer", "2000000000", "", true);
    }

    @Test
    void petitMot() {
        ok("500 merci", "500", "merci", false);
        ok("500 Merci pour les 3 spawners", "500", "Merci pour les 3 spawners", false);
        ok("500 2 spawners", "500", "2 spawners", false);
        ok("5000 100 spawners", "5000", "100 spawners", false);
        ok("50k merci !", "50000", "merci !", false);
        ok("2000000 pour l'île confirmer", "2000000", "pour l'île", true);
        ok("50 kilos de blé", "50", "kilos de blé", false);
    }

    @Test
    void unMontantQuiPeutSeLireDeDeuxFaconsEstRefuse() {
        etat(Saisie.Etat.AMBIGU, "1 500 merci");
        etat(Saisie.Etat.AMBIGU, "500 100 spawners");
        etat(Saisie.Etat.AMBIGU, "50 k merci");
        etat(Saisie.Etat.AMBIGU, "5 m de terrain");
        etat(Saisie.Etat.AMBIGU, "100 0");
        etat(Saisie.Etat.AMBIGU, "5 0 0 0");
        etat(Saisie.Etat.AMBIGU, "1500 2");
    }

    @Test
    void sansMontantLisible() {
        etat(Saisie.Etat.ILLISIBLE, "");
        etat(Saisie.Etat.ILLISIBLE, "merci");
        etat(Saisie.Etat.ILLISIBLE, "-500");
        etat(Saisie.Etat.ILLISIBLE, "6e6");
        etat(Saisie.Etat.ILLISIBLE, "0");
        etat(Saisie.Etat.ILLISIBLE, "confirmer");
    }

    @Test
    void unMontantTropHautNEstPasUnMontantIllisible() {
        ok("100000000000", "100000000000", "", false);
        for (String montant : new String[]{"100000000000,01", "200000000000", "200md", "200 md", "200 000 000 000", "200md merci",
                "200000000000 confirmer"}) {
            etat(Saisie.Etat.TROP_HAUT, montant);
        }
        etat(Saisie.Etat.AMBIGU, "200000000000 5");
        assertEquals(Saisie.Etat.TROP_HAUT, Saisie.exacte("pay Bruno 200md merci".split(" "), 2, "confirmer", MAX).etat());
        Textes t = new Textes(YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml")));
        for (String cle : new String[]{"envoi.montant-trop-haut", "envoi.erreur-maximum"}) {
            assertTrue(t.texte(cle, "max", Montants.nombre(MAX.doubleValue())).contains("100 000 000 000 SHCoins"), cle);
        }
    }

    /** « /pay <suite> » : les mots tels que la suite de la commande les lit, le pseudo d'abord. */
    private static String remis(String suite) {
        return String.join(" ", Saisie.pseudoDAbord(("pay " + suite).split(" "))).substring(4);
    }

    @Test
    void leMontantTapeAvantLePseudo() {
        assertEquals("Bob 500", remis("500 Bob"));
        assertEquals("Bob 1,5M", remis("1,5M Bob"));
        assertEquals("Bob 50.000.000 confirmer", remis("50.000.000 Bob confirmer"));
        assertEquals("Bob 500 merci pour les 3 spawners", remis("500 Bob merci pour les 3 spawners"));
        assertEquals("Bob 200md", remis("200md Bob"), "trop haut : la phrase du maximum, pas « illisible »");
        assertEquals(".Bob_2 500", remis("500 .Bob_2"), "joueur Bedrock");
        assertEquals("2Pac 500", remis("500 2Pac"), "un pseudo qui commence par un chiffre");
        Saisie s = Saisie.lire(Saisie.pseudoDAbord("pay 2000000 Bob merci confirmer".split(" ")), 2, "confirmer", MAX);
        assertEquals(0, new BigDecimal("2000000").compareTo(s.montant()));
        assertEquals("merci", s.mot());
        assertTrue(s.confirme());
    }

    @Test
    void lOrdreNormalPrimeDesQueLeSecondMotPeutEtreUnMontant() {
        for (String suite : new String[]{"Bob 500", "Bob 500 merci", "500 1000", "100k 50k", "500 1000 Bob", "1000 _500_",
                "10 000 Bob", "10 500 Bob", "1,5 M Bob", "500 k Bob", "2 md Bob", "500 3b", "500 5.", "500 -5", "500 €", "500 *", "500",
                "3b Bob", "0 Bob", "-5 Bob", "1e3 Bob", "Bob merci"}) {
            assertEquals(suite, remis(suite));
        }
    }

    /** Ce qu'EssentialsX lirait à sa façon (3 et 2 000 milliards, 5 millions) sans confirmation : jamais laissé passer. */
    @Test
    void ceQuEssentialsLiraitAutrementEstRefuse() {
        for (String montant : new String[]{"3b", "1.25B", "2t", "5.m", "12.34.56m"}) {
            etat(Saisie.Etat.ILLISIBLE, montant);
        }
    }

    @Test
    void lesChampsDUneFenetreNeSeMelangentPas() {
        Saisie s = Saisie.exacte("pay Bruno 500 100 spawners".split(" "), 2, "confirmer", MAX);
        assertEquals(0, new BigDecimal("500").compareTo(s.montant()));
        assertEquals("100 spawners", s.mot());
        s = Saisie.exacte("pay Bruno 500 k".split(" "), 2, "confirmer", MAX);
        assertEquals(0, new BigDecimal("500").compareTo(s.montant()));
        assertEquals("k", s.mot());
        s = Saisie.exacte("pay Bruno 2000000 pour toi confirmer".split(" "), 2, "confirmer", MAX);
        assertTrue(s.confirme());
        assertEquals("pour toi", s.mot());
        assertFalse(Saisie.exacte("pay Bruno 500".split(" "), 2, "confirmer", MAX).confirme());
    }

    @Test
    void motNettoye() {
        assertEquals("merci beaucoup", Saisie.mot("  merci \t beaucoup \n"));
        assertEquals("cRouge &cRouge", Saisie.mot("§cRouge &cRouge"));
        assertEquals("ab", Saisie.mot("a\u200Bb"));
        assertEquals("", Saisie.mot(" § "));
    }
}
