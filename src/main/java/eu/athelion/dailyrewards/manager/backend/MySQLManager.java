package eu.athelion.dailyrewards.manager.backend;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.configuration.file.Config;
import eu.athelion.dailyrewards.data.DataManager;
import eu.athelion.dailyrewards.manager.reward.RewardType;
import eu.athelion.dailyrewards.user.UserHandler;

import java.io.IOException;
import java.sql.*;
import java.util.*;
import java.util.logging.Level;

/**
 * SQL backend for MySQL, MariaDB and PostgreSQL. Every statement is parameterised
 * and the column names come from {@link SqlDialect#VALUE_COLUMNS}, never from the
 * caller.
 */
public class MySQLManager {
	private static final String DEFAULT_TABLE = "Rewards";

	private static HikariDataSource dataSource;
	private static BackendType backendType;
	private static SqlDialect dialect;
	// The name as the database reports it, MySQL is case-sensitive on Linux.
	private static String table = DEFAULT_TABLE;

	public static void init() {
		if (Config.BACKEND.asString().equalsIgnoreCase("SQLITE"))
			return;

		try {
			backendType = BackendType.valueOf(Config.BACKEND.asUppercase());
		} catch (IllegalArgumentException ex) {
			throw new IllegalStateException("Unknown backend '" + Config.BACKEND.asString()
					+ "', valid values are " + Arrays.toString(BackendType.values()));
		}
		dialect = SqlDialect.of(backendType);

		final String address = Config.MYSQL_IP.asString() + ":" + Config.MYSQL_PORT.asString()
				+ "/" + Config.MYSQL_DATABASE_NAME.asString();

		final String driverClassName;
		final ClassLoader driverClassLoader;
		final String jdbcUrl;
		try {
			switch (backendType) {
				case MARIADB:
					driverClassLoader = DriverLoader.load(DriverLoader.Driver.MARIADB);
					driverClassName = DriverLoader.Driver.MARIADB.getDriverClass();
					jdbcUrl = "jdbc:mariadb://" + address;
					break;
				case POSTGRESQL:
					driverClassLoader = DriverLoader.load(DriverLoader.Driver.POSTGRESQL);
					driverClassName = DriverLoader.Driver.POSTGRESQL.getDriverClass();
					jdbcUrl = "jdbc:postgresql://" + address;
					break;
				default:
					// Newer servers ship Connector/J 8+, older ones (e.g. 1.8) the 5.1 driver.
					driverClassLoader = MySQLManager.class.getClassLoader();
					driverClassName = findClass(driverClassLoader, "com.mysql.cj.jdbc.Driver", "com.mysql.jdbc.Driver");
					if (driverClassName == null) {
						throw new IllegalStateException("No MySQL driver found on this server, use the MARIADB backend instead.");
					}
					jdbcUrl = "jdbc:mysql://" + address + "?rewriteBatchedStatements=true";
					break;
			}
		} catch (IOException ex) {
			throw new IllegalStateException("Cannot load the " + backendType + " driver: " + ex.getMessage(), ex);
		}

		// Hikari loads the driver through the context class loader, which has to be
		// the one holding the downloaded jar.
		final Thread thread = Thread.currentThread();
		final ClassLoader previousClassLoader = thread.getContextClassLoader();
		thread.setContextClassLoader(driverClassLoader);
		try {
			HikariConfig config = new HikariConfig();
			config.setDriverClassName(driverClassName);
			config.setJdbcUrl(jdbcUrl);
			config.setUsername(Config.MYSQL_USERNAME.asString());
			config.setPassword(Config.MYSQL_PASSWORD.asString());

			config.setPoolName("dailyrewards-pool");
			config.setMaximumPoolSize(Config.MYSQL_POOL_SETTINGS_MAXIMUM_POOL_SIZE.asInt());
			config.setMinimumIdle(Config.MYSQL_POOL_SETTINGS_MINIMUM_IDLE.asInt());
			config.setMaxLifetime(Config.MYSQL_POOL_SETTINGS_MAXIMUM_LIFETIME.asLong());
			config.setConnectionTimeout(Config.MYSQL_POOL_SETTINGS_CONNECTION_TIMEOUT.asLong());
			config.setIdleTimeout(0);

			Config.MYSQL_PROPERTIES.asStringMap().forEach(config::addDataSourceProperty);

			dataSource = new HikariDataSource(config);
		} finally {
			thread.setContextClassLoader(previousClassLoader);
		}

		try (Connection connection = getConnection()) {
			prepareTable(connection);
		} catch (SQLException ex) {
			throw new IllegalStateException("Cannot prepare the rewards table: " + ex.getMessage(), ex);
		}

		DataManager.setUsingMysql(true);
	}

	/**
	 * Creates the table, or migrates one created by an older version (no primary
	 * key, cooldowns stored as text) to the current layout.
	 */
	private static void prepareTable(Connection connection) throws SQLException {
		final String existingTable = findTable(connection, DEFAULT_TABLE);
		if (existingTable == null) {
			execute(connection, dialect.createTable(DEFAULT_TABLE));
			table = DEFAULT_TABLE;
			return;
		}

		table = existingTable;
		ensureColumns(connection, table);

		if (!hasPrimaryKey(connection, table)) {
			migrateLegacyTable(connection);
		}
	}

	private static void migrateLegacyTable(Connection connection) {
		final String migratedTable = table + "_migration";
		final String backupTable = table + "_backup_" + (System.currentTimeMillis() / 1000L);
		final java.util.logging.Logger logger = DailyRewardsPlugin.get().getLogger();

		logger.info("Migrating table " + table + " to the new layout, the original is kept as " + backupTable + "...");
		try {
			execute(connection, dialect.dropTableIfExists(migratedTable));
			execute(connection, dialect.createTable(migratedTable));
			execute(connection, dialect.copyLegacyRows(table, migratedTable));
			for (String statement : dialect.swapTables(table, migratedTable, backupTable)) {
				execute(connection, statement);
			}
			logger.info("Migration of " + table + " finished.");
		} catch (SQLException ex) {
			// The old table keeps working, just without the primary key.
			logger.log(Level.SEVERE, "Migration of " + table + " failed, the original table is used as it is.", ex);
			try {
				execute(connection, dialect.dropTableIfExists(migratedTable));
			} catch (SQLException ignored) {
			}
		}
	}

	public static void createPlayer(final String uuid) {
		if (MySQLManager.playerExists(uuid)) {
			return;
		}

		final long now = System.currentTimeMillis();
		final long hour = 60L * 60L * 1000L;
		try (Connection connection = getConnection();
			 PreparedStatement statement = connection.prepareStatement(dialect.insertIgnore(table))) {
			statement.setString(1, uuid);
			statement.setLong(2, Config.DAILY_AVAILABLE_AFTER_FIRST_JOIN.asBoolean() ? 0 : now + Config.DAILY_COOLDOWN.asLong() * hour);
			statement.setLong(3, Config.WEEKLY_AVAILABLE_AFTER_FIRST_JOIN.asBoolean() ? 0 : now + Config.WEEKLY_COOLDOWN.asLong() * hour);
			statement.setLong(4, Config.MONTHLY_AVAILABLE_AFTER_FIRST_JOIN.asBoolean() ? 0 : now + Config.MONTHLY_COOLDOWN.asLong() * hour);
			// Written explicitly so a changed default in config.yml applies to new players.
			statement.setInt(5, Config.JOIN_NOTIFICATION_BY_DEFAULT.asBoolean() ? 1 : 0);
			statement.setInt(6, Config.AUTO_CLAIM_REWARDS_ON_JOIN_BY_DEFAULT.asBoolean() ? 1 : 0);
			statement.executeUpdate();
		} catch (SQLException ex) {
			DailyRewardsPlugin.get().getLogger().warning("Failed to create player " + uuid + "!\n" + ex.getLocalizedMessage());
		}
	}

	public static boolean playerExists(final String uuid) {
		try (Connection connection = getConnection();
			 PreparedStatement statement = connection.prepareStatement(dialect.exists(table))) {
			statement.setString(1, uuid);
			try (ResultSet resultSet = statement.executeQuery()) {
				return resultSet.next();
			}
		} catch (SQLException ex) {
			DailyRewardsPlugin.get().getLogger().warning("Failed to check if player " + uuid + " exists!\n" + ex.getLocalizedMessage());
			return false;
		}
	}

	/**
	 * @return false when nothing was written, e.g. the player has no row yet
	 */
	public static boolean updatePlayer(UUID uniqueId, Map<String, Object> changes) {
		if (DailyRewardsPlugin.isWithinMainThread()) {
			DailyRewardsPlugin.get().getLogger().warning("Action cannot be performed within main thread!");
			return false;
		}

		Optional.ofNullable(UserHandler.getUser(uniqueId)).ifPresent(
				user -> user.updateData(changes)
		);

		final List<String> columns = new ArrayList<>();
		final List<Long> values = new ArrayList<>();
		for (Map.Entry<String, Object> change : changes.entrySet()) {
			final String column = findColumn(change.getKey());
			final Long value = toLong(change.getValue());
			if (column == null || value == null) {
				DailyRewardsPlugin.get().getLogger().warning(String.format(
						"Skipping unknown value %s=%s for %s.", change.getKey(), change.getValue(), uniqueId));
				continue;
			}
			columns.add(column);
			values.add(value);
		}

		if (columns.isEmpty()) {
			return false;
		}

		try (Connection connection = getConnection();
			 PreparedStatement statement = connection.prepareStatement(dialect.update(table, columns))) {
			for (int i = 0; i < values.size(); i++) {
				statement.setLong(i + 1, values.get(i));
			}
			statement.setString(values.size() + 1, uniqueId.toString());
			return statement.executeUpdate() > 0;
		} catch (SQLException ex) {
			DailyRewardsPlugin.get().getLogger().warning("Failed to update cooldown for " + uniqueId + "!\n" + ex.getLocalizedMessage());
			return false;
		}
	}

	/**
	 * Always returns a mutable map, the user keeps writing into it.
	 */
	public static Map<String, Object> getRewardsCooldown(final UUID uuid) {
		final Map<String, Object> cooldowns = new HashMap<>();
		if (DailyRewardsPlugin.isWithinMainThread()) {
			DailyRewardsPlugin.get().getLogger().warning("Action cannot be performed within main thread!");
			return cooldowns;
		}

		try (Connection connection = getConnection();
			 PreparedStatement statement = connection.prepareStatement(dialect.select(table))) {
			statement.setString(1, uuid.toString());
			try (ResultSet resultSet = statement.executeQuery()) {
				if (resultSet.next()) {
					cooldowns.put(RewardType.DAILY.toString(), resultSet.getLong("daily"));
					cooldowns.put(RewardType.WEEKLY.toString(), resultSet.getLong("weekly"));
					cooldowns.put(RewardType.MONTHLY.toString(), resultSet.getLong("monthly"));
					cooldowns.put("joinNotification", resultSet.getLong("joinNotification"));
					cooldowns.put("autoClaim", resultSet.getLong("autoClaim"));
				}
			}
		} catch (SQLException exception) {
			DailyRewardsPlugin.get().getLogger().warning("Failed to load rewards for " + uuid + "!\n" + exception.getLocalizedMessage());
			return new HashMap<>();
		}

		return cooldowns;
	}

	/**
	 * Closes the pool, otherwise every plugin reload leaves its connections open.
	 */
	public static void close() {
		if (dataSource != null && !dataSource.isClosed()) {
			dataSource.close();
		}
		dataSource = null;
		DriverLoader.close();
		DataManager.setUsingMysql(false);
	}

	private static void ensureColumns(Connection connection, String table) throws SQLException {
		final Set<String> existing = new HashSet<>();
		try (ResultSet columns = connection.getMetaData().getColumns(catalog(connection), null, table, null)) {
			while (columns.next()) {
				existing.add(columns.getString("COLUMN_NAME").toLowerCase(Locale.ENGLISH));
			}
		}

		for (String column : Arrays.asList("joinNotification", "autoClaim")) {
			if (!existing.contains(column.toLowerCase(Locale.ENGLISH))) {
				execute(connection, dialect.addColumn(table, column));
			}
		}
	}

	/**
	 * Looks the table up in the current database only. A null catalog made MySQL
	 * search every database on the server.
	 */
	private static String findTable(Connection connection, String name) throws SQLException {
		String match = null;
		try (ResultSet tables = connection.getMetaData().getTables(catalog(connection), null, "%", new String[]{"TABLE"})) {
			while (tables.next()) {
				final String tableName = tables.getString("TABLE_NAME");
				if (tableName.equals(name)) return tableName;
				if (tableName.equalsIgnoreCase(name)) match = tableName;
			}
		}
		return match;
	}

	private static boolean hasPrimaryKey(Connection connection, String table) throws SQLException {
		try (ResultSet keys = connection.getMetaData().getPrimaryKeys(catalog(connection), null, table)) {
			return keys.next();
		}
	}

	private static String catalog(Connection connection) throws SQLException {
		// In PostgreSQL the catalog is the database and the tables live in schemas.
		return backendType == BackendType.POSTGRESQL ? null : connection.getCatalog();
	}

	private static void execute(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}

	private static String findColumn(String key) {
		for (String column : SqlDialect.VALUE_COLUMNS) {
			if (column.equalsIgnoreCase(key)) return column;
		}
		return null;
	}

	private static Long toLong(Object value) {
		if (value instanceof Number) return ((Number) value).longValue();
		if (value instanceof Boolean) return (Boolean) value ? 1L : 0L;
		if (value == null) return null;
		try {
			return Long.parseLong(value.toString().trim());
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private static String findClass(ClassLoader classLoader, String... classNames) {
		for (String className : classNames) {
			try {
				Class.forName(className, false, classLoader);
				return className;
			} catch (ClassNotFoundException | LinkageError ignored) {
			}
		}
		return null;
	}

	private static Connection getConnection() throws SQLException {
		if (dataSource == null) {
			throw new SQLException("Unable to get a connection from the pool because the dataSource is null");
		}

		Connection connection = dataSource.getConnection();
		if (connection == null) {
			throw new SQLException("Unable to get a connection from the pool.");
		}
		return connection;
	}
}
