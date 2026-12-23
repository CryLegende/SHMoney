package org.Cry_Legende.sHMoney;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ce qu'un joueur tape après le pseudo d'un /pay ou d'une demande : un montant, un petit mot facultatif et le mot de
 * confirmation. Le montant peut s'écrire avec des espaces (« 1 500 000 », « 1,5 M ») tant qu'il n'y a pas de petit mot
 * derrière : « 1 500 merci » se lirait de deux façons, il est refusé plutôt que deviné.
 */
record Saisie(Etat etat, BigDecimal montant, String mot, boolean confirme) {

    enum Etat {
        OK,
        /** Pas de montant lisible. */
        ILLISIBLE,
        /** Le montant ne se sépare pas à coup sûr de ce qui suit. */
        AMBIGU
    }

    private static final Pattern NOMBRE = Pattern.compile("[0-9][0-9.,_']*");
    private static final Pattern DEBUT_DE_MILLIERS = Pattern.compile("[0-9]{1,3}");
    private static final Pattern MILLIERS = Pattern.compile("[0-9]{3}");
    private static final Pattern FIN_DE_MILLIERS = Pattern.compile("[0-9]{3}(?:[.,][0-9]{1,2})?(?:k|m|md)?");
    private static final Set<String> MULTIPLES = Set.of("k", "m", "md");

    /** Lit les mots à partir de « debut ». */
    static Saisie lire(String[] mots, int debut, String motConfirmer, BigDecimal maximum) {
        boolean confirme = confirme(mots, debut, motConfirmer);
        int fin = mots.length - (confirme ? 1 : 0);
        if (fin <= debut) {
            return new Saisie(Etat.ILLISIBLE, null, "", confirme);
        }
        String[] m = Arrays.copyOfRange(mots, debut, fin);
        for (int i = 0; i < m.length; i++) {
            m[i] = m[i].toLowerCase(Locale.ROOT);
        }
        if (m.length == 1 || montantAvecEspaces(m)) {
            BigDecimal v = Montants.lire(String.join("", m), maximum);
            return new Saisie(v == null ? Etat.ILLISIBLE : Etat.OK, v, "", confirme);
        }
        BigDecimal v = Montants.lire(m[0], maximum);
        if (v == null) {
            return new Saisie(Etat.ILLISIBLE, null, "", confirme);
        }
        boolean milliers = DEBUT_DE_MILLIERS.matcher(m[0]).matches() && FIN_DE_MILLIERS.matcher(m[1]).matches();
        if (milliers || MULTIPLES.contains(m[1]) || Arrays.stream(m).allMatch(x -> NOMBRE.matcher(x).matches())) {
            return new Saisie(Etat.AMBIGU, null, "", confirme);
        }
        return new Saisie(Etat.OK, v, String.join(" ", Arrays.copyOfRange(mots, debut + 1, fin)), confirme);
    }

    /** Pareil quand le montant est le premier mot à coup sûr (les champs d'une fenêtre) : tout le reste est le petit mot. */
    static Saisie exacte(String[] mots, int debut, String motConfirmer, BigDecimal maximum) {
        boolean confirme = confirme(mots, debut, motConfirmer);
        int fin = mots.length - (confirme ? 1 : 0);
        BigDecimal v = fin <= debut ? null : Montants.lire(mots[debut], maximum);
        if (v == null) {
            return new Saisie(Etat.ILLISIBLE, null, "", confirme);
        }
        return new Saisie(Etat.OK, v, String.join(" ", Arrays.copyOfRange(mots, debut + 1, fin)), confirme);
    }

    private static boolean confirme(String[] mots, int debut, String motConfirmer) {
        return mots.length > debut + 1 && mots[mots.length - 1].equalsIgnoreCase(motConfirmer);
    }

    /** « 1 500 000 », « 1 500,50 », « 50 k », « 1 500 k » : rien d'autre qu'un montant. */
    private static boolean montantAvecEspaces(String[] m) {
        int fin = m.length;
        if (MULTIPLES.contains(m[fin - 1])) {
            fin--;
            if (fin == 1) {
                return NOMBRE.matcher(m[0]).matches();
            }
        }
        if (fin < 2 || !DEBUT_DE_MILLIERS.matcher(m[0]).matches() || !FIN_DE_MILLIERS.matcher(m[fin - 1]).matches()) {
            return false;
        }
        for (int i = 1; i < fin - 1; i++) {
            if (!MILLIERS.matcher(m[i]).matches()) {
                return false;
            }
        }
        return true;
    }

    /** Un petit mot tel qu'il est gardé : sans caractère de contrôle ni §, les espaces en trop retirés. */
    static String mot(String brut) {
        StringBuilder sb = new StringBuilder(brut.length());
        brut.codePoints().forEach(c -> {
            if (c != '§' && !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT) {
                sb.appendCodePoint(Character.isWhitespace(c) || Character.isSpaceChar(c) ? ' ' : c);
            }
        });
        return sb.toString().replaceAll(" +", " ").trim();
    }
}
