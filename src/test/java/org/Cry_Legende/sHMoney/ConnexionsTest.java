package org.Cry_Legende.sHMoney;

import com.zaxxer.hikari.HikariConfig;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Base absente au démarrage : une seule demande attend, les suivantes échouent tout de suite, et tout reprend quand elle revient. */
class ConnexionsTest {

    /** Une base qu'on coupe et qu'on rallume. */
    private static DataSource base(AtomicBoolean allumee) {
        Connection connexion = (Connection) Proxy.newProxyInstance(ConnexionsTest.class.getClassLoader(), new Class<?>[]{Connection.class},
                (p, m, a) -> switch (m.getName()) {
                    case "isValid", "getAutoCommit" -> true;
                    case "isClosed", "isReadOnly" -> false;
                    case "getTransactionIsolation" -> Connection.TRANSACTION_REPEATABLE_READ;
                    case "getNetworkTimeout" -> 0;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> null;
                });
        return (DataSource) Proxy.newProxyInstance(ConnexionsTest.class.getClassLoader(), new Class<?>[]{DataSource.class}, (p, m, a) -> {
            if (m.getName().equals("getConnection")) {
                if (!allumee.get()) {
                    throw new SQLException("Connection refused");
                }
                return connexion;
            }
            return switch (m.getName()) {
                case "getLoginTimeout" -> 0;
                case "hashCode" -> System.identityHashCode(p);
                case "toString" -> "base d'essai";
                default -> null;
            };
        });
    }

    private static long duree(org.junit.jupiter.api.function.Executable demande) throws Throwable {
        long debut = System.nanoTime();
        demande.execute();
        return (System.nanoTime() - debut) / 1_000_000;
    }

    @Test
    void personneNAttendUneBaseEnPanne() throws Throwable {
        AtomicBoolean allumee = new AtomicBoolean();
        HikariConfig reglages = new HikariConfig();
        reglages.setDataSource(base(allumee));
        reglages.setMaximumPoolSize(2);
        reglages.setMinimumIdle(1);
        reglages.setConnectionTimeout(1000);
        Connexions connexions = new Connexions(reglages);
        try {
            assertThrows(SQLException.class, connexions::prendre);
            for (int i = 0; i < 50; i++) {
                long attente = duree(() -> assertThrows(SQLException.class, connexions::prendre));
                assertTrue(attente < 200, "attente de " + attente + " ms");
            }

            allumee.set(true);
            long limite = System.currentTimeMillis() + 15_000;
            boolean revenue = false;
            while (!revenue && System.currentTimeMillis() < limite) {
                try {
                    connexions.prendre().close();
                    revenue = true;
                } catch (SQLException encore) {
                    Thread.sleep(50);
                }
            }
            assertTrue(revenue, "la base est revenue, les demandes échouent encore");
        } finally {
            connexions.fermer();
        }
    }
}
