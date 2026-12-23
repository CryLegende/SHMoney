package org.Cry_Legende.sHMoney;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Textes de messages.yml. Le fichier du jar sert de valeurs par défaut : une clé absente du fichier du serveur garde le
 * texte du jar, une valeur vide posée exprès reste muette. Codes &amp; et &amp;#rrggbb, [/commande] cliquable.
 */
final class Textes {

    static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&').hexCharacter('#').hexColors().build();
    private static final Pattern COMMANDE = Pattern.compile("\\[(/[^\\[\\]]+)]");
    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM");

    private final YamlConfiguration fichier;

    Textes(YamlConfiguration fichier) {
        this.fichier = fichier;
    }

    /** Le texte de « cle » avec ses remplacements {nom}, vide si absent. */
    String texte(String cle, String... remplacements) {
        String texte = fichier.getString(cle);
        return texte == null ? "" : remplacer(texte, remplacements);
    }

    /** Les lignes de « cle » (liste, ou un seul texte), sans remplacement. */
    List<String> lignes(String cle) {
        if (fichier.isList(cle)) {
            return fichier.getStringList(cle);
        }
        String t = fichier.getString(cle);
        return t == null ? List.of() : List.of(t);
    }

    static String remplacer(String texte, String... remplacements) {
        String t = texte;
        for (int i = 0; i + 1 < remplacements.length; i += 2) {
            t = t.replace("{" + remplacements[i] + "}", remplacements[i + 1]);
        }
        return t;
    }

    /** Envoie « cle » dans le chat ; un message vide n'est pas envoyé. */
    void envoyer(CommandSender a, String cle, String... remplacements) {
        String texte = texte(cle, remplacements);
        if (!texte.isEmpty()) {
            a.sendMessage(chat(texte));
        }
    }

    /**
     * Pose à la place de {nom} un texte écrit par un joueur, tel quel : ni couleur, ni commande cliquable, ni placeholder. À
     * faire en dernier, sur un texte déjà mis en forme.
     */
    static Component poser(Component c, String nom, String valeur) {
        return c.replaceText(TextReplacementConfig.builder().matchLiteral("{" + nom + "}").replacement(Component.text(valeur)).build());
    }

    /** Envoie « cle » avec un petit mot à la place de {mot} ({@link #poser}). */
    void envoyerMot(CommandSender a, String cle, String mot) {
        String texte = texte(cle);
        if (!texte.isEmpty()) {
            a.sendMessage(poser(chat(texte), "mot", mot));
        }
    }

    /** Des boutons cliquables sur une ligne : « ligne » avec {boutons} remplacé par les boutons, séparés par « separateur ». */
    Component boutons(String ligne, String separateur, List<Component> boutons) {
        Component entre = chat(separateur);
        Component tous = Component.empty();
        for (int i = 0; i < boutons.size(); i++) {
            tous = i == 0 ? tous.append(boutons.get(i)) : tous.append(entre).append(boutons.get(i));
        }
        return chat(ligne).replaceText(TextReplacementConfig.builder().matchLiteral("{boutons}").replacement(tous).build());
    }

    /** Un bouton de chat : son texte, la commande lancée au clic. */
    Component bouton(String texte, String commande) {
        return chat(texte).clickEvent(ClickEvent.runCommand("/" + commande));
    }

    /** Un message de chat : couleurs, et chaque [/commande] devient la commande cliquable (sans les crochets). */
    Component chat(String texte) {
        Component c = LEGACY.deserialize(texte);
        return c.replaceText(TextReplacementConfig.builder().match(COMMANDE).replacement((r, b) -> {
            String commande = r.group(1);
            return b.content(commande).clickEvent(ClickEvent.runCommand(commande));
        }).build());
    }

    /** Un texte d'objet (nom, ligne de description) : couleurs, jamais en italique. */
    static Component objet(String texte) {
        return LEGACY.deserialize(texte).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    static List<Component> objets(List<String> lignes) {
        List<Component> out = new ArrayList<>(lignes.size());
        for (String l : lignes) {
            out.add(objet(l));
        }
        return out;
    }

    /** « à l'instant », « il y a 5 min », « il y a 2 h », « hier à 18:40 », « le 28/11 à 18:40 ». */
    String quand(long ms, ZoneId fuseau) {
        long ecart = System.currentTimeMillis() - ms;
        if (ecart < 60_000) {
            return texte("temps.instant");
        }
        if (ecart < 3_600_000) {
            return texte("temps.minutes", "n", String.valueOf(ecart / 60_000));
        }
        ZonedDateTime z = Instant.ofEpochMilli(ms).atZone(fuseau);
        LocalDate aujourdhui = LocalDate.now(fuseau);
        if (z.toLocalDate().equals(aujourdhui)) {
            return texte("temps.heures", "n", String.valueOf(ecart / 3_600_000));
        }
        if (z.toLocalDate().equals(aujourdhui.minusDays(1))) {
            return texte("temps.hier", "heure", HEURE.format(z));
        }
        return texte("temps.date", "date", DATE.format(z), "heure", HEURE.format(z));
    }

    /** Le jour d'une ligne qui réunit une journée : « aujourd'hui de 06:02 à 14:18 », « hier », « le 12/12 ». */
    String quandJour(long debut, long fin, ZoneId fuseau) {
        ZonedDateTime d = Instant.ofEpochMilli(debut).atZone(fuseau);
        ZonedDateTime f = Instant.ofEpochMilli(fin).atZone(fuseau);
        LocalDate aujourdhui = LocalDate.now(fuseau);
        if (f.toLocalDate().equals(aujourdhui)) {
            String a = HEURE.format(d);
            String b = HEURE.format(f);
            return a.equals(b) ? texte("temps.jour-aujourdhui-un", "heure", b) : texte("temps.jour-aujourdhui", "debut", a, "fin", b);
        }
        if (f.toLocalDate().equals(aujourdhui.minusDays(1))) {
            return texte("temps.jour-hier");
        }
        return texte("temps.jour-date", "date", DATE.format(f));
    }
}
