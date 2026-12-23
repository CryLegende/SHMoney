package org.Cry_Legende.sHMoney;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * Placeholders %shmoney_...% (jamais chargée sans PlaceholderAPI). Tout se lit en mémoire, sans attendre la base :
 * <ul>
 *     <li>solde : l'argent du joueur ;</li>
 *     <li>absence : l'argent reçu par /pay pendant son absence, en une ligne courte, vide s'il n'y en a pas ;</li>
 *     <li>banque_solde, banque_limite : l'argent de la banque de son île et le plafond des dépôts des membres ;</li>
 *     <li>banque_jour, banque_jour_&lt;source&gt; : ce que la banque a reçu aujourd'hui (toutes sources ou une) ;</li>
 *     <li>banque_jour_brut, banque_jour_brut_&lt;source&gt; : pareil en nombre brut (1500.5), pour comparer.</li>
 * </ul>
 * Montants au format « 2 500,50 » ; « 0 » sans île.
 */
final class ExpansionPapi extends PlaceholderExpansion {

    private final SHMoney plugin;

    ExpansionPapi(SHMoney plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "shmoney";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Cry_Legende";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer p, @NotNull String params) {
        if (p == null) {
            return "";
        }
        String k = params.toLowerCase(java.util.Locale.ROOT);
        if (k.equals("solde")) {
            return plugin.economie() == null ? "0" : Montants.nombre(plugin.economie().getBalance(p));
        }
        if (k.equals("absence")) {
            return plugin.absence(p.getUniqueId());
        }
        if (!k.startsWith("banque_")) {
            return null;
        }
        UUID id = p.getUniqueId();
        if (k.equals("banque_solde") || k.equals("banque_limite")) {
            LienIle.Infos i = plugin.ileDisponible() ? LienIle.infos(id) : null;
            if (i == null) {
                return "0";
            }
            if (k.equals("banque_solde")) {
                return Montants.nombre(i.solde() == null ? 0 : i.solde().doubleValue());
            }
            return i.limite() == null || i.limite().signum() < 0 ? plugin.textes().texte("banque.sans-limite")
                    : Montants.nombre(i.limite().doubleValue());
        }
        boolean brut;
        String source;
        if (k.equals("banque_jour") || k.equals("banque_jour_brut")) {
            brut = k.endsWith("_brut");
            source = null;
        } else if (k.startsWith("banque_jour_brut_")) {
            brut = true;
            source = params.substring("banque_jour_brut_".length());
        } else if (k.startsWith("banque_jour_")) {
            brut = false;
            source = params.substring("banque_jour_".length());
        } else {
            return null;
        }
        UUID ile = plugin.ileDisponible() ? LienIle.ile(id) : null;
        double v = ile == null || plugin.banque() == null ? 0 : plugin.banque().entreesDuJour(ile, source);
        return brut ? Montants.brut(BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP)) : Montants.nombre(v);
    }
}
