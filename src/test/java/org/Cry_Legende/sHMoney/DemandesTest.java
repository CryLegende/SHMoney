package org.Cry_Legende.sHMoney;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Les demandes d'argent : jamais payées deux fois, jamais bavardes, jamais en rafale. */
class DemandesTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BRUNO = UUID.randomUUID();
    private static final UUID CHLOE = UUID.randomUUID();
    private static final long DUREE = 120_000;
    private static final long ATTENTE = 30_000;
    private static final long REPOS = 600_000;

    private final Demandes demandes = new Demandes();

    private static Demandes.Demande de(UUID qui, UUID a, long quand) {
        return new Demandes.Demande(qui, qui.toString(), a, a.toString(), new BigDecimal("500"), "", quand + DUREE);
    }

    private Demandes.Refus demander(Demandes.Demande d, long quand) {
        return demandes.demander(d, quand, ATTENTE, 3).refus();
    }

    @Test
    void leBoutonDUneAncienneDemandeNePaiePasLaSuivante() {
        Demandes.Demande avant = new Demandes.Demande(ALICE, "Alice", BRUNO, "Bruno", new BigDecimal("1000"), "", DUREE);
        assertNull(demander(avant, 0));
        demandes.depart(ALICE);
        Demandes.Demande apres = new Demandes.Demande(ALICE, "Alice", BRUNO, "Bruno", new BigDecimal("950000"), "", ATTENTE + DUREE);
        assertNull(demander(apres, ATTENTE));
        String ancienBouton = Montants.brut(avant.montant());
        assertFalse(demandes.recues(BRUNO, ATTENTE).getFirst().porte(ancienBouton));
        assertTrue(demandes.recues(BRUNO, ATTENTE).getFirst().porte(Montants.brut(apres.montant())));
        assertTrue(new Demandes.Demande(ALICE, "Alice", BRUNO, "Bruno", new BigDecimal("2500.50"), "", DUREE).porte("2500.5"));
    }

    @Test
    void unePayeeNeSePaiePasDeuxFois() {
        Demandes.Demande d = de(ALICE, BRUNO, 0);
        assertNull(demander(d, 0));
        assertEquals(List.of(d), demandes.recues(BRUNO, 1_000));
        assertTrue(demandes.prendre(d, 1_000));
        assertFalse(demandes.prendre(d, 1_000), "double clic");
        assertTrue(demandes.recues(BRUNO, 1_000).isEmpty());
        assertFalse(demandes.terminer(d, DUREE, REPOS), "payée : rien n'expire");
        // après un paiement, seulement l'attente normale
        assertEquals(Demandes.Refus.ATTENTE, demander(de(ALICE, BRUNO, 2_000), 2_000));
        assertNull(demander(de(ALICE, BRUNO, ATTENTE), ATTENTE));
    }

    @Test
    void uneSeuleALaFoisVersLeMemeJoueur() {
        assertNull(demander(de(ALICE, BRUNO, 0), 0));
        assertEquals(Demandes.Refus.ATTENTE, demander(de(ALICE, CHLOE, 10_000), 10_000));
        assertEquals(Demandes.Refus.DEJA, demander(de(ALICE, BRUNO, 40_000), 40_000));
        assertNull(demander(de(ALICE, CHLOE, 40_000), 40_000));
        assertNull(demander(de(BRUNO, ALICE, 40_000), 40_000), "l'autre sens est une autre demande");
    }

    @Test
    void expireeOuRefuseeAttendAvantDeRevenir() {
        Demandes.Demande d = de(ALICE, BRUNO, 0);
        demander(d, 0);
        assertFalse(demandes.prendre(d, DUREE), "trop tard");
        assertTrue(demandes.recues(BRUNO, DUREE).isEmpty());
        assertTrue(demandes.terminer(d, DUREE, REPOS));
        assertFalse(demandes.terminer(d, DUREE, REPOS));
        assertEquals(new Demandes.Reponse(Demandes.Refus.REPOS, REPOS - 1_000), demandes.demander(de(ALICE, BRUNO, 0), DUREE + 1_000, ATTENTE, 3));
        assertNull(demander(de(ALICE, BRUNO, DUREE + REPOS), DUREE + REPOS));

        Demandes.Demande e = de(CHLOE, BRUNO, 0);
        demander(e, 0);
        assertTrue(demandes.refuser(e, false, 5_000, REPOS));
        assertFalse(demandes.refuser(e, false, 5_000, REPOS));
        assertFalse(demandes.prendre(e, 5_000));
        assertEquals(Demandes.Refus.REPOS, demander(de(CHLOE, BRUNO, 60_000), 60_000));
    }

    @Test
    void refuseeEnSilenceRienNeLeMontre() {
        Demandes.Demande d = de(ALICE, BRUNO, 0);
        demander(d, 0);
        assertTrue(demandes.refuser(d, true, 5_000, REPOS));
        assertTrue(demandes.recues(BRUNO, 5_000).isEmpty(), "disparue pour celui qui l'a reçue");
        assertFalse(demandes.prendre(d, 5_000));
        assertFalse(demandes.refuser(d, false, 5_000, REPOS));
        assertEquals(Demandes.Refus.DEJA, demander(de(ALICE, BRUNO, 60_000), 60_000), "encore en cours pour celle qui l'a faite");
        assertTrue(demandes.terminer(d, DUREE, REPOS), "expire à l'heure, comme sans réponse");
        assertEquals(Demandes.Refus.REPOS, demander(de(ALICE, BRUNO, DUREE), DUREE));
    }

    @Test
    void pasPlusDeTroisRecues() {
        for (int i = 0; i < 3; i++) {
            assertNull(demander(de(UUID.randomUUID(), BRUNO, 0), 0));
        }
        assertEquals(Demandes.Refus.TROP_RECUES, demander(de(ALICE, BRUNO, 0), 0));
        demandes.refuser(demandes.recues(BRUNO, 0).get(0), true, 0, REPOS);
        assertNull(demander(de(ALICE, BRUNO, 0), 0), "une demande refusée en silence ne prend plus de place");
    }

    @Test
    void unVirementDuMemeMontantEteintLaDemande() {
        Demandes.Demande d = de(ALICE, BRUNO, 0);
        demander(d, 0);
        demandes.payee(BRUNO, ALICE, new BigDecimal("499"));
        assertEquals(1, demandes.recues(BRUNO, 1).size());
        demandes.payee(ALICE, BRUNO, new BigDecimal("500"));
        assertEquals(1, demandes.recues(BRUNO, 1).size(), "l'autre sens ne compte pas");
        demandes.payee(BRUNO, ALICE, new BigDecimal("500.00"));
        assertTrue(demandes.recues(BRUNO, 1).isEmpty());
        assertFalse(demandes.prendre(d, 1));
    }

    @Test
    void celuiQuiPartAnnuleSesDemandes() {
        Demandes.Demande d = de(ALICE, BRUNO, 0);
        demander(d, 0);
        demandes.depart(BRUNO);
        assertEquals(1, demandes.recues(BRUNO, 1).size(), "celles qu'il a reçues vont à leur terme");
        demandes.depart(ALICE);
        assertFalse(demandes.prendre(d, 1));
        assertFalse(demandes.terminer(d, DUREE, REPOS));
        assertEquals(Demandes.Refus.ATTENTE, demander(de(ALICE, BRUNO, 1), 1), "se reconnecter ne remet pas l'attente à zéro");
    }
}
