package org.Cry_Legende.sHMoney;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regroupement des mouvements des banques d'île : jour, fusion par joueur, sens, sources, reprise. */
class RegroupementBanqueTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final long MIN = 60_000L;
    private static final UUID ILE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID ILE2 = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private static RegroupementBanque nouveau() {
        return new RegroupementBanque(10 * MIN, PARIS, Set.of("membre", "casino", "staff"));
    }

    private static long t(int jour, int heure, int minute) {
        return LocalDateTime.of(2026, 12, jour, heure, minute).atZone(PARIS).toInstant().toEpochMilli();
    }

    private static RegroupementBanque.Mouvement m(UUID ile, long quand, String source, UUID joueur, boolean entree, double montant) {
        return new RegroupementBanque.Mouvement(ile, quand, source, joueur, entree, montant);
    }

    private static List<RegroupementBanque.Ligne> tout(RegroupementBanque g) {
        g.toutFermer();
        List<RegroupementBanque.Ligne> l = new ArrayList<>(g.aInserer());
        l.addAll(g.morceaux());
        return l;
    }

    @Test
    void venteAutomatiqueUneLigneParJourSourceEtSens() {
        RegroupementBanque g = nouveau();
        // 1 219 dépôts des coffres dans la journée, souvent plusieurs dans la même milliseconde
        for (int k = 0; k < 1219; k++) {
            g.ajouter(m(ILE, t(13, 6, 2) + k * 25_000L, "coffres", null, true, 0.48 + k));
        }
        g.ajouter(m(ILE, t(13, 7, 0), "shops", null, true, 100));
        g.ajouter(m(ILE, t(13, 7, 0), "shops", null, true, 50));
        g.ajouter(m(ILE, t(13, 8, 0), "shops", null, false, 30));
        g.ajouter(m(ILE2, t(13, 8, 0), "coffres", null, true, 5));
        g.ajouter(m(ILE, t(14, 0, 1), "coffres", null, true, 7));
        assertEquals(0, g.ouvertes(), "aucune ligne par joueur");
        List<RegroupementBanque.Ligne> l = tout(g);
        assertEquals(5, l.size(), "coffres 13, shops ventes, shops rachats, autre île, coffres 14");
        RegroupementBanque.Ligne coffres = l.stream().filter(x -> x.ile.equals(ILE) && x.source.equals("coffres")
                && x.jour.equals(LocalDate.of(2026, 12, 13))).findFirst().orElseThrow();
        assertEquals(1219, coffres.nombre);
        assertEquals(t(13, 6, 2), coffres.debut);
        assertEquals(t(13, 6, 2) + 1218 * 25_000L, coffres.fin);
        assertEquals(1219 * 0.48 + 1218 * 1219 / 2.0, coffres.montant, 0.001);
        assertNull(coffres.joueur, "pas de joueur sur une ligne du jour");
        assertEquals(RegroupementBanque.groupe(ILE, "coffres", true, LocalDate.of(2026, 12, 13)), coffres.groupe);
        RegroupementBanque.Ligne ventes = l.stream().filter(x -> x.source.equals("shops") && x.entree).findFirst().orElseThrow();
        assertEquals(2, ventes.nombre);
        assertEquals(150, ventes.montant, 0.001);
        RegroupementBanque.Ligne rachats = l.stream().filter(x -> x.source.equals("shops") && !x.entree).findFirst().orElseThrow();
        assertEquals(1, rachats.nombre);
        assertEquals(30, rachats.montant, 0.001);
    }

    @Test
    void fusionDixMinutesParJoueurSourceEtSens() {
        RegroupementBanque g = nouveau();
        g.ajouter(m(ILE, t(13, 10, 0), "membre", A, true, 1000));
        g.ajouter(m(ILE, t(13, 10, 5), "membre", A, true, 500));
        g.ajouter(m(ILE, t(13, 10, 14), "membre", A, true, 250)); // 9 min après le précédent : même ligne
        g.ajouter(m(ILE, t(13, 10, 15), "membre", A, false, 100)); // autre sens : autre ligne
        g.ajouter(m(ILE, t(13, 10, 15), "membre", B, true, 40)); // autre joueur : autre ligne
        g.ajouter(m(ILE, t(13, 10, 40), "membre", A, true, 1)); // 26 min plus tard : nouvelle ligne
        g.ajouter(m(ILE, t(13, 10, 41), "casino", A, false, 20)); // autre source : autre ligne
        List<RegroupementBanque.Ligne> l = tout(g);
        assertEquals(5, l.size());
        RegroupementBanque.Ligne premiere = l.stream().filter(x -> x.joueur.equals(A) && x.entree && x.nombre == 3).findFirst().orElseThrow();
        assertEquals(1750, premiere.montant, 0.001);
        assertEquals(t(13, 10, 0), premiere.debut);
        assertEquals(t(13, 10, 14), premiere.fin);
        assertNull(premiere.groupe, "une ligne par joueur n'a pas de groupe");
        assertTrue(l.stream().anyMatch(x -> x.joueur.equals(A) && x.entree && x.nombre == 1 && x.montant == 1));
        assertTrue(l.stream().anyMatch(x -> x.source.equals("casino") && !x.entree));
    }

    @Test
    void uneLigneParJoueurFermeeApresDixMinutesOuAuChangementDeJour() {
        RegroupementBanque g = nouveau();
        g.ajouter(m(ILE, t(13, 23, 58), "membre", A, true, 10));
        g.fermer(t(13, 23, 59));
        assertEquals(1, g.ouvertes(), "encore ouverte");
        assertTrue(g.aInserer().isEmpty());
        g.ajouter(m(ILE, t(14, 0, 3), "membre", A, true, 10)); // 5 min plus tard mais le lendemain
        assertEquals(1, g.aInserer().size(), "la ligne de la veille est fermée");
        assertEquals(1, g.ouvertes());
        g.fermer(t(14, 0, 14));
        assertEquals(2, g.aInserer().size(), "fermée 11 min après son dernier mouvement");
        assertEquals(0, g.ouvertes());
        g.ecrit();
        assertTrue(g.vide());
    }

    @Test
    void staffSansJoueurReuniParFusion() {
        RegroupementBanque g = nouveau();
        g.ajouter(m(ILE, t(13, 12, 0), "staff", null, true, 1_000_000));
        g.ajouter(m(ILE, t(13, 12, 1), "staff", null, true, 1_000_000));
        g.ajouter(m(ILE, t(13, 12, 2), "staff", null, false, 500));
        List<RegroupementBanque.Ligne> l = tout(g);
        assertEquals(2, l.size());
        assertTrue(l.stream().allMatch(x -> x.groupe == null));
        assertTrue(l.stream().anyMatch(x -> x.entree && x.nombre == 2 && x.montant == 2_000_000));
    }

    @Test
    void montantNulIgnore() {
        RegroupementBanque g = nouveau();
        g.ajouter(m(ILE, t(13, 12, 0), "coffres", null, true, 0));
        g.ajouter(m(ILE, t(13, 12, 0), "membre", A, true, 0));
        assertTrue(g.vide());
        assertEquals(0, g.ouvertes());
    }

    @Test
    void memoireEtBaseReunies() {
        RegroupementBanque g = nouveau();
        g.ajouter(m(ILE, t(13, 14, 0), "coffres", null, true, 30));
        g.ajouter(m(ILE, t(13, 14, 1), "membre", A, true, 5));
        g.ajouter(m(ILE2, t(13, 14, 1), "membre", B, true, 5));
        String groupe = RegroupementBanque.groupe(ILE, "coffres", true, LocalDate.of(2026, 12, 13));
        List<RegroupementBanque.Lue> base = List.of(
                new RegroupementBanque.Lue(t(13, 6, 0), t(13, 13, 0), "coffres", null, true, 100, 40, groupe),
                new RegroupementBanque.Lue(t(13, 9, 0), t(13, 9, 0), "membre", B, false, 7, 1, null));
        List<RegroupementBanque.Lue> memoire = g.enMemoire(ILE, 0);
        assertEquals(2, memoire.size(), "seulement cette île");
        List<RegroupementBanque.Lue> r = RegroupementBanque.reunir(base, memoire);
        assertEquals(3, r.size(), "le morceau rejoint sa ligne du jour");
        assertEquals("membre", r.get(0).source(), "plus récente d'abord");
        RegroupementBanque.Lue jour = r.get(1);
        assertEquals(130, jour.montant(), 0.001);
        assertEquals(41, jour.nombre());
        assertEquals(t(13, 6, 0), jour.debut());
        assertEquals(t(13, 14, 0), jour.fin());
        assertEquals(1, g.enMemoire(ILE, 1).size(), "filtre membres");
        assertEquals(1, g.enMemoire(ILE, 2).size(), "filtre ventes automatiques");
        assertTrue(g.enMemoire(ILE, 2).get(0).auto());
    }

    @Test
    void repriseDeLAncienHistorique() {
        Sources s = Sources.lire(YamlConfiguration.loadConfiguration(new File("src/main/resources/sources.yml")));
        List<RegroupementBanque.Mouvement> anciens = new ArrayList<>();
        // désordre volontaire : la reprise remet dans l'ordre
        anciens.add(Banque.ancien(s, ILE, A, true, t(12, 10, 5), 200));
        anciens.add(Banque.ancien(s, ILE, null, true, t(12, 9, 0), 3.5));
        anciens.add(Banque.ancien(s, ILE, A, true, t(12, 10, 0), 100));
        anciens.add(Banque.ancien(s, ILE, null, true, t(12, 20, 0), 7201));
        anciens.add(Banque.ancien(s, ILE, null, true, t(12, 20, 0), 0.48));
        anciens.add(Banque.ancien(s, ILE, null, true, t(13, 1, 0), 2));
        anciens.add(Banque.ancien(s, ILE, B, false, t(12, 11, 0), 50));
        anciens.add(Banque.ancien(s, ILE, null, false, t(12, 11, 0), 9));
        assertEquals("membre", anciens.get(0).source());
        assertEquals("coffres", anciens.get(1).source(), "dépôt sans joueur = ventes des coffres");
        assertEquals("staff", anciens.get(7).source(), "retrait sans joueur = commande");
        List<RegroupementBanque.Ligne> l = Banque.regrouper(anciens, nouveau());
        assertEquals(5, l.size(), "A (2 dépôts réunis), B retrait, staff, coffres du 12, coffres du 13");
        RegroupementBanque.Ligne a = l.stream().filter(x -> A.equals(x.joueur)).findFirst().orElseThrow();
        assertEquals(2, a.nombre);
        assertEquals(300, a.montant, 0.001);
        RegroupementBanque.Ligne c12 = l.stream().filter(x -> x.source.equals("coffres") && x.jour.getDayOfMonth() == 12).findFirst().orElseThrow();
        assertEquals(3, c12.nombre);
        assertEquals(7204.98, c12.montant, 0.001);
        assertEquals(t(12, 9, 0), c12.debut);
        assertEquals(t(12, 20, 0), c12.fin);
    }

    @Test
    void entreesDuJour() {
        Banque.EntreesDuJour e = new Banque.EntreesDuJour();
        LocalDate j13 = LocalDate.of(2026, 12, 13);
        LocalDate j14 = LocalDate.of(2026, 12, 14);
        assertEquals(0, e.lire(ILE, null, j13));
        e.ajouter(ILE, "coffres", j13, 10);
        e.ajouter(ILE, "coffres", j13, 5);
        e.ajouter(ILE, "shops", j13, 1.5);
        e.ajouter(ILE2, "shops", j13, 99);
        assertEquals(15, e.lire(ILE, "coffres", j13), 0.001);
        assertEquals(16.5, e.lire(ILE, null, j13), 0.001);
        assertEquals(0, e.lire(ILE, "membre", j13));
        assertEquals(0, e.lire(null, null, j13));
        assertEquals(0, e.lire(ILE, null, j14), "le lendemain, rien tant qu'aucun dépôt n'est arrivé");
        e.ajouter(ILE, "coffres", j14, 3);
        e.ajouter(ILE, "coffres", j13, 1000); // en retard, de la veille : ignoré
        assertEquals(3, e.lire(ILE, null, j14), 0.001);
        assertEquals(0, e.lire(ILE2, null, j14));
        e.remplacer(j14, Map.of(ILE2, Map.of("shops", 4.0)));
        assertEquals(4, e.lire(ILE2, "shops", j14), 0.001);
        assertFalse(e.lire(ILE, null, j14) > 0);
    }
}
