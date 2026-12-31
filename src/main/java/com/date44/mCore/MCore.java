package com.date44.mCore;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class MCore extends JavaPlugin {
    private static final String DATABASE_FILE_NAME = "mcore.db";
    private static final String SQLITE_JDBC_PREFIX = "jdbc:sqlite:";
    private static final String DEFAULT_METRICS_HOST = "127.0.0.1";
    private static final int DEFAULT_METRICS_PORT = 8765;
    private static final long DEFAULT_METRICS_INTERVAL_TICKS = 20L;

    private static MCore instance;

    private final Permissions permissions = new Permissions();
    private final Services services = new Services();
    private final Metrics metrics = new Metrics();
    private Database database;
    private Localization localization;
    private Reputation reputation;
    private MetricsServer metricsServer;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        try {
            database = new Database(new File(getDataFolder(), DATABASE_FILE_NAME));
            localization = new Localization(this, database);
            reputation = new Reputation(database, getConfig(), getLogger());
            registerLanguageCommand();
            registerMetricsGauges();
            startMetricsServer();
            getLogger().info("MCore enabled.");
        } catch (SQLException exception) {
            getLogger().log(
                    Level.SEVERE,
                    "Could not initialize MCore storage or localization",
                    exception);
            Bukkit.getPluginManager().disablePlugin(this);
        }
    }

    private void registerMetricsGauges() {
        metrics.registerGauge(
                this,
                "database.size_bytes",
                () -> new File(getDataFolder(), DATABASE_FILE_NAME).length());
        metrics.registerGauge(
                this,
                "languages.loaded",
                () -> localization == null ? 0 : localization.languages().size());
    }

    private void startMetricsServer() {
        if (!getConfig().getBoolean("metrics.enabled", true)) {
            return;
        }
        String host = getConfig().getString("metrics.host", DEFAULT_METRICS_HOST);
        if (host == null || host.isBlank()) {
            host = DEFAULT_METRICS_HOST;
        }
        int port = getConfig().getInt("metrics.port", DEFAULT_METRICS_PORT);
        String token = getConfig().getString("metrics.token", "");
        long interval = getConfig().getLong(
                "metrics.snapshot-interval-ticks",
                DEFAULT_METRICS_INTERVAL_TICKS);
        metricsServer = new MetricsServer(
                this,
                host.trim(),
                port,
                token == null ? "" : token,
                interval);
        if (!metricsServer.start()) {
            metricsServer = null;
        }
    }

    private void registerLanguageCommand() {
        PluginCommand command = getCommand("language");
        if (command == null) {
            getLogger().warning("Command 'language' is not defined in plugin.yml.");
            return;
        }
        LanguageCommand executor = new LanguageCommand(localization, getLogger());
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    @Override
    public void onDisable() {
        if (metricsServer != null) {
            metricsServer.stop();
            metricsServer = null;
        }
        metrics.clear(this);
        services.clear();
        reputation = null;
        localization = null;
        Database currentDatabase = database;
        database = null;
        if (currentDatabase != null) {
            currentDatabase.close();
        }
        instance = null;
    }

    public static MCore getInstance() {
        if (instance == null) {
            throw new IllegalStateException("MCore is not enabled");
        }
        return instance;
    }

    public Permissions permissions() {
        return permissions;
    }

    public Database database() {
        if (database == null) {
            throw new IllegalStateException("MCore database is unavailable");
        }
        return database;
    }

    public Localization localization() {
        if (localization == null) {
            throw new IllegalStateException("MCore localization is unavailable");
        }
        return localization;
    }

    public Reputation reputation() {
        if (reputation == null) {
            throw new IllegalStateException("MCore reputation is unavailable");
        }
        return reputation;
    }

    /**
     * Returns the shared service registry used by plugins to expose optional
     * APIs without depending on each other at runtime.
     */
    public Services services() {
        return services;
    }

    /**
     * Returns the shared metrics registry used by plugins to report counters
     * and gauges through the metrics HTTP endpoint.
     */
    public Metrics metrics() {
        return metrics;
    }

    public static final class Permissions {
        public void register(Plugin owner, String... nodes) {
            PluginManager pluginManager = Bukkit.getPluginManager();
            for (String node : nodes) {
                if (pluginManager.getPermission(node) != null) {
                    continue;
                }
                pluginManager.addPermission(new Permission(node));
            }
        }

        public boolean has(Player player, String node) {
            return player.hasPermission(node);
        }
    }

    /**
     * Thread-safe registry of plugin-provided services keyed by their public
     * contract type. Services are optional: callers receive an empty result
     * when the providing plugin is not installed or registered.
     */
    public static final class Services {
        private final Map<Class<?>, Object> registered = new ConcurrentHashMap<>();

        private Services() {
        }

        public <T> void register(Class<T> type, T service) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(service, "service");
            if (!type.isInstance(service)) {
                throw new IllegalArgumentException(
                        "Service does not implement " + type.getName());
            }
            registered.put(type, service);
        }

        /**
         * Removes the service only if it is still the same instance, so a
         * reloaded provider does not remove a newer registration.
         */
        public <T> boolean unregister(Class<T> type, T service) {
            if (type == null || service == null) {
                return false;
            }
            return registered.remove(type, service);
        }

        public <T> Optional<T> get(Class<T> type) {
            if (type == null) {
                return Optional.empty();
            }
            Object service = registered.get(type);
            return type.isInstance(service)
                    ? Optional.of(type.cast(service))
                    : Optional.empty();
        }

        private void clear() {
            registered.clear();
        }
    }

    public static final class Database {
        private final Connection connection;

        private Database(File file) throws SQLException {
            ensureParentDirectoryExists(file);
            connection = DriverManager.getConnection(SQLITE_JDBC_PREFIX + file.getAbsolutePath());
        }

        private static void ensureParentDirectoryExists(File file) throws SQLException {
            File parentDirectory = file.getParentFile();
            if (parentDirectory == null || parentDirectory.exists()) {
                return;
            }
            if (!parentDirectory.mkdirs()) {
                throw new SQLException("Could not create MCore data directory");
            }
        }

        public synchronized void execute(String sql) throws SQLException {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }

        public synchronized int update(String sql, StatementBinder binder) throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                binder.bind(statement);
                return statement.executeUpdate();
            }
        }

        public synchronized void query(String sql, StatementBinder binder, ResultHandler handler)
                throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                binder.bind(statement);
                try (ResultSet results = statement.executeQuery()) {
                    handler.handle(results);
                }
            }
        }

        private synchronized void close() {
            try {
                connection.close();
            } catch (SQLException exception) {
                Bukkit.getLogger().log(
                        Level.WARNING,
                        "Could not close MCore SQLite database",
                        exception);
            }
        }
    }

    @FunctionalInterface
    public interface StatementBinder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    @FunctionalInterface
    public interface ResultHandler {
        void handle(ResultSet results) throws SQLException;
    }
}
