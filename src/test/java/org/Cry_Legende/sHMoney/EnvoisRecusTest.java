package org.Cry_Legende.sHMoney;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** L'argent reçu pendant l'absence d'un joueur, réuni par joueur qui l'a envoyé, et sa ligne courte. */
class EnvoisRecusTest {

    private static Textes textes() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(Path.of("src/main/resources/messages.yml").toFile());
        return new Textes(y);
    }

    @Test
    void unSeulJoueur() throws Exception {
        EnvoisRecus r = EnvoisRecus.de(List.of(new Base.Recu(7, "LAPRAI", 1000), new Base.Recu(9, "LAPRAI", 500.5)));
        assertEquals("&7Argent reçu de &eLAPRAI &8• &a+1 500,50 SHCoins", r.ligne(textes()));
        assertEquals(9, r.dernierId());
        assertFalse(r.montre().get());
    }

    @Test
    void plusieursJoueurs() throws Exception {
        EnvoisRecus r = EnvoisRecus.de(List.of(new Base.Recu(1, "A", 1000), new Base.Recu(2, "B", 20), new Base.Recu(3, "A", 11_000_000)));
        assertEquals("&7Argent reçu de &e2 joueurs &8• &a+11 001 020 SHCoins", r.ligne(textes()));
        assertEquals(List.of("A", "B"), List.copyOf(r.parJoueur().keySet()));
        assertEquals(11_001_000, r.parJoueur().get("A"));
    }
}
