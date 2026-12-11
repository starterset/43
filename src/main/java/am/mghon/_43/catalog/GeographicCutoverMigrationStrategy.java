package am.mghon._43.catalog;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.stereotype.Component;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

/**
 * Stages Flyway at V17 when an existing database has unreconciled legacy region data
 * so the application can boot for editor reconciliation before V18 cutover runs.
 */
@Component
class GeographicCutoverMigrationStrategy implements FlywayMigrationStrategy {
    private static final Logger log = LoggerFactory.getLogger(GeographicCutoverMigrationStrategy.class);
    private static final MigrationVersion STAGE_VERSION = MigrationVersion.fromVersion("17");
    private static final MigrationVersion CUTOVER_VERSION = MigrationVersion.fromVersion("18");
    private static final String PG_RAISE_EXCEPTION = "P0001";
    private static final List<String> CUTOVER_GUARD_MESSAGES = List.of(
            "Unresolved legacy region mappings block geographic matching cutover",
            "Tours with broad legacy region tags require assigned countries before cutover",
            "Active traveler-region options require a concrete geographic target before cutover");

    private static boolean isCleanStageState(MigrationInfo current) {
        if (current == null || current.getState() != MigrationState.SUCCESS || current.getVersion() == null) {
            return false;
        }
        var version = current.getVersion();
        return version.isAtLeast(STAGE_VERSION.getVersion())
                && !version.isAtLeast(CUTOVER_VERSION.getVersion());
    }

    private static String cutoverGuardMessage(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && PG_RAISE_EXCEPTION.equals(sql.getSQLState())) {
                String message = sql.getMessage();
                if (message != null) {
                    for (String expected : CUTOVER_GUARD_MESSAGES) {
                        if (message.contains(expected)) {
                            return expected;
                        }
                    }
                }
            }
        }
        return null;
    }

    @Override
    public void migrate(Flyway flyway) {
        var target = flyway.getConfiguration().getTarget();
        if (target != null && !MigrationVersion.LATEST.equals(target)) {
            flyway.migrate();
            return;
        }
        var pending = flyway.info().pending();
        boolean cutoverPending = Arrays.stream(pending)
                .map(MigrationInfo::getVersion)
                .anyMatch(CUTOVER_VERSION::equals);
        boolean laterPending = Arrays.stream(pending)
                .map(MigrationInfo::getVersion)
                .anyMatch(version -> version != null && version.isNewerThan(CUTOVER_VERSION));
        if (!cutoverPending || laterPending) {
            flyway.migrate();
            return;
        }
        boolean earlierPending = Arrays.stream(pending)
                .map(MigrationInfo::getVersion)
                .anyMatch(version -> version != null && !version.isNewerThan(STAGE_VERSION));
        if (earlierPending) {
            Flyway.configure()
                    .configuration(flyway.getConfiguration())
                    .target(STAGE_VERSION)
                    .load()
                    .migrate();
        }
        try {
            flyway.migrate();
        } catch (FlywayException error) {
            String guardMessage = cutoverGuardMessage(error);
            var current = flyway.info().current();
            if (guardMessage != null && isCleanStageState(current)) {
                log.warn("Deferring Flyway V18 geographic matching cutover ({}). "
                        + "Reconcile legacy region mappings at /staff/editor/destinations/reconciliation "
                        + "and restart to complete cutover.", guardMessage);
                return;
            }
            throw error;
        }
    }
}
