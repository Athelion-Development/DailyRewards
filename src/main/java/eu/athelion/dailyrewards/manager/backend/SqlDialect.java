package eu.athelion.dailyrewards.manager.backend;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The SQL that differs between the supported databases. Kept free of any Bukkit
 * dependency so the statements can be checked on their own.
 */
public enum SqlDialect {
    MYSQL,
    POSTGRESQL;

    /**
     * Every column except id, in the order used by {@link #insertIgnore(String)}.
     */
    public static final List<String> VALUE_COLUMNS = Collections.unmodifiableList(
            Arrays.asList("daily", "weekly", "monthly", "joinNotification", "autoClaim"));

    public static SqlDialect of(BackendType backendType) {
        return backendType == BackendType.POSTGRESQL ? POSTGRESQL : MYSQL;
    }

    /**
     * id is the primary key, which the original table lacked: without it every
     * lookup scanned the whole table and concurrent inserts created duplicates.
     * Cooldowns are BIGINT; the original "long" type is MEDIUMTEXT in MySQL and
     * does not exist at all in PostgreSQL.
     */
    public String createTable(String table) {
        return "CREATE TABLE IF NOT EXISTS " + table + " ("
                + "id VARCHAR(36) NOT NULL PRIMARY KEY, "
                + "daily BIGINT NOT NULL DEFAULT 0, "
                + "weekly BIGINT NOT NULL DEFAULT 0, "
                + "monthly BIGINT NOT NULL DEFAULT 0, "
                + "joinNotification INT NOT NULL DEFAULT 0, "
                + "autoClaim INT NOT NULL DEFAULT 0)";
    }

    /**
     * Inserts a row with id followed by {@link #VALUE_COLUMNS}, doing nothing when
     * the id already exists.
     */
    public String insertIgnore(String table) {
        final String columns = "id, " + String.join(", ", VALUE_COLUMNS);
        final String values = "?, ?, ?, ?, ?, ?";
        switch (this) {
            case POSTGRESQL:
                return "INSERT INTO " + table + " (" + columns + ") VALUES (" + values + ") ON CONFLICT DO NOTHING";
            default:
                return "INSERT IGNORE INTO " + table + " (" + columns + ") VALUES (" + values + ")";
        }
    }

    public String select(String table) {
        return "SELECT " + String.join(", ", VALUE_COLUMNS) + " FROM " + table + " WHERE id = ?";
    }

    public String exists(String table) {
        return "SELECT 1 FROM " + table + " WHERE id = ?";
    }

    /**
     * @param columns validated column names, never user input
     */
    public String update(String table, List<String> columns) {
        final StringBuilder builder = new StringBuilder("UPDATE ").append(table).append(" SET ");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) builder.append(", ");
            builder.append(columns.get(i)).append(" = ?");
        }
        return builder.append(" WHERE id = ?").toString();
    }

    public String addColumn(String table, String column) {
        return "ALTER TABLE " + table + " ADD COLUMN " + column + " INT NOT NULL DEFAULT 0";
    }

    /**
     * Copies the original table into the new one, merging duplicate ids. The
     * latest cooldown wins, so a merged player never gets a reward early.
     */
    public String copyLegacyRows(String legacyTable, String newTable) {
        final StringBuilder select = new StringBuilder("SELECT id");
        for (String column : VALUE_COLUMNS) {
            select.append(", COALESCE(MAX(").append(toBigint(column)).append("), 0)");
        }
        select.append(" FROM ").append(legacyTable).append(" WHERE id IS NOT NULL GROUP BY id");

        return "INSERT INTO " + newTable + " (id, " + String.join(", ", VALUE_COLUMNS) + ") " + select;
    }

    /**
     * Swaps the migrated table in and keeps the original one as a backup.
     */
    public List<String> swapTables(String table, String migratedTable, String backupTable) {
        switch (this) {
            case POSTGRESQL:
                return Arrays.asList(
                        "ALTER TABLE " + table + " RENAME TO " + backupTable,
                        "ALTER TABLE " + migratedTable + " RENAME TO " + table);
            default:
                // A single RENAME TABLE is atomic, other servers never see the table missing.
                return Collections.singletonList(
                        "RENAME TABLE " + table + " TO " + backupTable + ", " + migratedTable + " TO " + table);
        }
    }

    public String dropTableIfExists(String table) {
        return "DROP TABLE IF EXISTS " + table;
    }

    private String toBigint(String column) {
        // The original cooldown columns are text, empty values would not convert.
        final String value = "NULLIF(TRIM(" + column + "), '')";
        switch (this) {
            case POSTGRESQL:
                return "CAST(" + value + " AS BIGINT)";
            default:
                return "CAST(" + value + " AS SIGNED)";
        }
    }
}
