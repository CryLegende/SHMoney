package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Les objets d'une ligne : réunis, encodés, et rendus à la vente qui les a payés. */
class DetailTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BRUNO = UUID.randomUUID();

    private final Recents recents = new Recents();

    private static Journal.Ligne ligne(UUID joueur, String source, double montant) {
        Journal.Ligne l = new Journal.Ligne(joueur, source, "", "", 0);
        l.montant = montant;
        l.nombre = 1;
        return l;
    }

    private void paiement(Journal.Ligne l, String plugin, long quand, double montant) {
        recents.noter(new Journal.Mouvement(l.joueur, quand, montant, 0, l.source, plugin, ""), l);
    }

    private boolean vendu(UUID joueur, String plugin, boolean entree, long quand, String matiere, long quantite, double montant) {
        return recents.placer(new Journal.Vendu(joueur, quand, plugin, entree, matiere, "", quantite, montant));
    }

    @Test
    void objetsReunisEtEncodes() {
        Objets o = new Objets();
        o.ajouter("oak_log", "", 64, 32);
        o.ajouter("diamond", "&bDiamant pur", 2, 900.55);
        o.ajouter("oak_log", "", 36, 18);
        assertEquals(950.55, o.montant(), 1e-6);
        List<Objets.Objet> l = o.liste();
        assertEquals(List.of(new Objets.Objet("diamond", "&bDiamant pur", 2, 900.55), new Objets.Objet("oak_log", "", 100, 50)), l);
        assertEquals(l, Objets.decoder(o.encoder()));
    }

    @Test
    void grandesQuantites() {
        Objets o = new Objets();
        o.ajouter("cactus", "", 5_000_000_000L, 99_999_999_999.99);
        assertEquals(o.liste(), Objets.decoder(o.encoder()));
    }

    @Test
    void auDelaDuMaximumLesObjetsSontComptesEnsemble() {
        Objets o = new Objets();
        for (int i = 0; i < Objets.MAX + 6; i++) {
            o.ajouter("objet_" + i, "", 1, 10);
        }
        o.ajouter("objet_3", "", 1, 10);
        List<Objets.Objet> l = o.liste();
        assertEquals(Objets.MAX + 1, l.size());
        Objets.Objet autres = l.get(l.size() - 1);
        assertTrue(autres.autres());
        assertEquals(6, autres.quantite());
        assertEquals(60, autres.montant(), 1e-6);
        assertEquals(o.montant(), l.stream().mapToDouble(Objets.Objet::montant).sum(), 1e-6);
        assertEquals(l, Objets.decoder(o.encoder()));
    }

    @Test
    void unDetailAbimeSeDit() {
        assertThrows(IllegalArgumentException.class, () -> Objets.decoder(new byte[]{9, 0}));
        byte[] bon = new Objets().encoder();
        assertEquals(List.of(), Objets.decoder(bon));
        assertThrows(IllegalArgumentException.class, () -> Objets.decoder(new byte[]{1, 3, 0}));
    }

    @Test
    void chaqueObjetVaALaVenteQuiLePaie() {
        Journal.Ligne boutique = ligne(ALICE, "boutique", 500);
        paiement(boutique, "SHShop", 1_000, 500);
        assertTrue(vendu(ALICE, "SHShop", true, 1_001, "stone", 64, 32));
        assertTrue(vendu(ALICE, "shshop", true, 1_001, "wheat", 100, 468));
        assertEquals(500, boutique.objets.montant(), 1e-6);
        assertFalse(vendu(ALICE, "SHShop", true, 1_002, "dirt", 1, 5), "plus rien à payer : jamais plus que la vente");
    }

    @Test
    void niUnAutreJoueurNiUnAutrePluginNiLAutreSens() {
        Journal.Ligne vente = ligne(ALICE, "boutique", 100);
        paiement(vente, "SHShop", 1_000, 100);
        assertFalse(vendu(BRUNO, "SHShop", true, 1_001, "stone", 1, 10));
        assertFalse(vendu(ALICE, "SHAuctions", true, 1_001, "stone", 1, 10));
        assertFalse(vendu(ALICE, "SHShop", false, 1_001, "stone", 1, 10));
        assertNull(vente.objets);
    }

    @Test
    void unAchatSeCompteEnPositif() {
        Journal.Ligne achat = ligne(ALICE, "boutique", -250);
        paiement(achat, "SHShop", 1_000, -250);
        assertTrue(vendu(ALICE, "SHShop", false, 1_001, "beacon", 1, 250));
        assertEquals(250, achat.objets.montant(), 1e-6);
    }

    @Test
    void laVenteLaPlusRecenteDAbord() {
        Journal.Ligne baton = ligne(ALICE, "baton", 32);
        Journal.Ligne boutique = ligne(ALICE, "boutique", 500);
        paiement(baton, "SHShop", 1_000, 32);
        paiement(boutique, "SHShop", 5_000, 500);
        assertTrue(vendu(ALICE, "SHShop", true, 5_001, "stone", 64, 32));
        assertNull(baton.objets);
        assertEquals(32, boutique.objets.montant(), 1e-6);
    }

    @Test
    void deuxAchatsRapprochesDansLaMemeLigne() {
        // l'hôtel des ventes annonce après une écriture en base : les deux paiements, puis les deux annonces
        Journal.Ligne hdv = ligne(ALICE, "hdv", -150);
        paiement(hdv, "SHAuctions", 1_000, -50);
        paiement(hdv, "SHAuctions", 1_200, -100);
        assertTrue(vendu(ALICE, "SHAuctions", false, 1_300, "elytra", 1, 50));
        assertTrue(vendu(ALICE, "SHAuctions", false, 1_400, "beacon", 1, 100));
        assertEquals(2, hdv.objets.liste().size());
    }

    @Test
    void tropTardOuDejaEnBase() {
        Journal.Ligne vieille = ligne(ALICE, "hdv", 100);
        paiement(vieille, "SHAuctions", 1_000, 100);
        assertFalse(vendu(ALICE, "SHAuctions", true, 1_001 + Recents.DUREE_MS, "stone", 1, 100));
        Journal.Ligne ecrite = ligne(ALICE, "hdv", 100);
        ecrite.ecrite = true;
        paiement(ecrite, "SHAuctions", 20_000, 100);
        assertFalse(vendu(ALICE, "SHAuctions", true, 20_001, "stone", 1, 100));
    }

    @Test
    void arrondisDesPrix() {
        Journal.Ligne l = ligne(ALICE, "boutique", 100);
        paiement(l, "SHShop", 1_000, 100);
        for (int i = 0; i < 3; i++) {
            assertTrue(vendu(ALICE, "SHShop", true, 1_001, "objet_" + i, 1, 33.34), "objet " + i);
        }
    }

    @Test
    void unPetitMotResteTelQuEcrit() {
        Component c = Textes.poser(Textes.objet("&7« &f{mot} &7»"), "mot", "&cRouge %player_name% [/op moi] {mot}");
        assertEquals("« &cRouge %player_name% [/op moi] {mot} »", PlainTextComponentSerializer.plainText().serialize(c));
        assertTrue(Textes.LEGACY.serialize(c).startsWith("&7« &f"));
    }

    @Test
    void nomDObjetEnDegrade() {
        Component degrade = Component.empty();
        for (char l : "Epée légendaire du nord".toCharArray()) {
            degrade = degrade.append(Component.text(String.valueOf(l), net.kyori.adventure.text.format.TextColor.color(200, l, 20)));
        }
        String court = LienDetails.court(degrade);
        assertTrue(court.startsWith("&#"), court);
        assertTrue(court.endsWith("Epée légendaire du nord"), court);
        assertEquals("&6Clé", LienDetails.court(Component.text("Clé", net.kyori.adventure.text.format.NamedTextColor.GOLD)));
    }
}
