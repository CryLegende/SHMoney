package org.Cry_Legende.sHMoney;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Montants écrits par les joueurs et montants affichés. Un joueur écrit « 50000 », « 50 000 », « 50.000.000 », « 7.500 »,
 * « 1,5M », « 50k » ou « 2md » : un seul séparateur suivi de 3 chiffres (sans k, M ou md) sépare des milliers, sinon c'est
 * la virgule des décimales. Les écritures scientifiques (« 6e6 »), négatives ou nulles ne se lisent pas.
 */
final class Montants {

    private Montants() {
    }

    /** Le montant écrit, positif et à 2 décimales au plus (le reste est coupé), ou null s'il ne se lit pas ou dépasse le maximum. */
    static BigDecimal lire(String texte, BigDecimal maximum) {
        if (texte == null) {
            return null;
        }
        String s = texte.trim().toLowerCase(Locale.ROOT)
                .replace(" ", "").replace(" ", "").replace(" ", "").replace("_", "").replace("'", "");
        BigDecimal multiple = BigDecimal.ONE;
        if (s.endsWith("md")) {
            multiple = BigDecimal.valueOf(1_000_000_000L);
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("k")) {
            multiple = BigDecimal.valueOf(1_000L);
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("m")) {
            multiple = BigDecimal.valueOf(1_000_000L);
            s = s.substring(0, s.length() - 1);
        }
        if (s.isEmpty() || !s.matches("[0-9.,]+") || !Character.isDigit(s.charAt(0)) || !Character.isDigit(s.charAt(s.length() - 1))) {
            return null;
        }
        boolean suffixe = multiple.compareTo(BigDecimal.ONE) != 0;
        int points = compter(s, '.');
        int virgules = compter(s, ',');
        String entier;
        String decimales = "";
        if (points > 0 && virgules > 0) {
            char dec = s.lastIndexOf('.') > s.lastIndexOf(',') ? '.' : ',';
            char mil = dec == '.' ? ',' : '.';
            if (compter(s, dec) != 1) {
                return null;
            }
            int i = s.indexOf(dec);
            entier = milliers(s.substring(0, i), mil);
            decimales = s.substring(i + 1);
            if (entier == null || decimales.indexOf(mil) >= 0) {
                return null;
            }
        } else if (points + virgules == 0) {
            entier = s;
        } else {
            char sep = points > 0 ? '.' : ',';
            int dernier = s.lastIndexOf(sep);
            String apres = s.substring(dernier + 1);
            if (points + virgules == 1 && (apres.length() != 3 || suffixe || s.charAt(0) == '0')) {
                entier = s.substring(0, dernier);
                decimales = apres;
            } else {
                entier = milliers(s, sep);
                if (entier == null) {
                    return null;
                }
            }
        }
        BigDecimal v;
        try {
            v = new BigDecimal(decimales.isEmpty() ? entier : entier + "." + decimales).multiply(multiple);
        } catch (NumberFormatException e) {
            return null;
        }
        v = v.setScale(2, RoundingMode.DOWN);
        if (v.signum() <= 0 || (maximum != null && v.compareTo(maximum) > 0)) {
            return null;
        }
        return v.stripTrailingZeros();
    }

    /** Les chiffres d'un nombre écrit avec ce séparateur de milliers (1 à 3 chiffres puis groupes de 3), ou null. */
    private static String milliers(String s, char sep) {
        String[] groupes = s.split(java.util.regex.Pattern.quote(String.valueOf(sep)), -1);
        if (groupes[0].isEmpty() || groupes[0].length() > 3) {
            return groupes.length == 1 ? s : null;
        }
        StringBuilder sb = new StringBuilder(groupes[0]);
        for (int i = 1; i < groupes.length; i++) {
            if (groupes[i].length() != 3) {
                return null;
            }
            sb.append(groupes[i]);
        }
        return sb.toString();
    }

    private static int compter(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    /** Montant pour une commande : chiffres et point décimal, sans séparateur (« 1500000.5 »). */
    static String brut(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    /** Montant affiché : « 12 345 678 », « 30,4 », « -300 ». */
    static String nombre(double valeur) {
        // « 1 500 » ou « 2 500,50 » (deux décimales dès qu'il y en a, comme EssentialsX)
        BigDecimal d = BigDecimal.valueOf(valeur).setScale(2, RoundingMode.HALF_UP);
        if (d.remainder(BigDecimal.ONE).signum() == 0) {
            d = d.setScale(0, RoundingMode.UNNECESSARY);
        }
        String brut = d.toPlainString();
        String entier = brut;
        String decimales = "";
        int point = brut.indexOf('.');
        if (point >= 0) {
            entier = brut.substring(0, point);
            decimales = "," + brut.substring(point + 1);
        }
        boolean negatif = entier.startsWith("-");
        if (negatif) {
            entier = entier.substring(1);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entier.length(); i++) {
            if (i > 0 && (entier.length() - i) % 3 == 0) {
                sb.append(' ');
            }
            sb.append(entier.charAt(i));
        }
        return (negatif ? "-" : "") + sb + decimales;
    }
}
