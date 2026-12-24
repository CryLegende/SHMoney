package org.Cry_Legende.sHMoney;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Les connexions à la base, qui peut être absente au démarrage ou tomber ensuite. Après un échec, le pool réessaie de lui-même
 * en arrière-plan (toutes les 5 secondes au plus) : tant qu'il n'a aucune connexion, les demandes échouent tout de suite, et un
 * menu s'ouvre sans son historique au lieu d'attendre la base.
 */
final class Connexions {

    private final HikariDataSource source;
    /** La dernière demande a échoué. */
    private volatile boolean enPanne;

    Connexions(HikariConfig reglages) {
        // la base n'est pas essayée ici, mais à la première demande
        reglages.setInitializationFailTimeout(-1);
        this.source = new HikariDataSource(reglages);
    }

    Connection prendre() throws SQLException {
        if (enPanne && source.getHikariPoolMXBean().getIdleConnections() == 0) {
            throw new SQLException("base injoignable, nouvel essai dans quelques secondes");
        }
        try {
            Connection co = source.getConnection();
            enPanne = false;
            return co;
        } catch (SQLException e) {
            enPanne = true;
            throw e;
        }
    }

    void fermer() {
        source.close();
    }
}
