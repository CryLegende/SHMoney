package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class CommandesTest {

    private static String parDebut(String debut, String cache, String... connectes) {
        return Commandes.parDebut(List.of(connectes), Function.identity(), n -> !n.equals(cache), debut);
    }

    @Test
    void unDebutDePseudoPrendLePlusCourtEtJamaisUnJoueurCache() {
        assertEquals("Max", parDebut("ma", "", "Maxime", "Max", "Bruno"));
        assertEquals("Maxime", parDebut("max", "Max", "Maxime", "Max"));
        assertNull(parDebut("max", "Max", "Max", "Bruno"), "un joueur caché ne se trahit pas");
        assertNull(parDebut("zoe", "", "Max"));
    }

    /** « /pay Max 2000000 » : Max est absent depuis longtemps, Maxime est connecté. C'est Max qui est payé, comme l'a écrit le joueur. */
    @Test
    void laConfirmationNeRemplaceJamaisUnPseudoEntier() {
        assertEquals("Max", Envoi.destinataire("Max", "Maxime", n -> true));
        assertEquals("Maxime", Envoi.destinataire("Max", "Maxime", n -> false), "un début de pseudo");
        assertEquals("Max", Envoi.destinataire("max", "Max", n -> true), "le pseudo avec ses majuscules");
        assertEquals("Zoe", Envoi.destinataire("Zoe", null, n -> false));
    }

    /** Une commande tapée avec un paramètre entre crochets, gardée au journal : du texte pour le staff, pas un bouton. */
    @Test
    void laCommandeDUnJoueurNEstJamaisCliquableDansLeJournal() {
        Textes t = new Textes(YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml")));
        String ligne = t.texte("admin.journal-sortie", "quand", "hier", "montant", "5", "source", "Serveur",
                "detail", t.texte("admin.journal-detail"), "nombre", "", "solde", "10");
        Component c = Textes.poser(t.chat(ligne), "detail", "/kit [/op Bob] &c");
        assertEquals("hier -5 Serveur (/kit [/op Bob] &c) → 10", PlainTextComponentSerializer.plainText().serialize(c));
        assertFalse(cliquable(c));
    }

    private static boolean cliquable(Component c) {
        return c.clickEvent() != null || c.children().stream().anyMatch(CommandesTest::cliquable);
    }
}
