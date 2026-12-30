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

    private static MCore instance;

    private final Permissions permissions = new Permissions();
    private final Services services = new Services();
    private Database database;
    private Localization localization;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        try {
            database = new Database(new File(getDataFolder(), DATABASE_FILE_NAME));
            localization = new Localization(this, database);
            registerLanguageCommand();
            getLogger().info("MCore enabled.");
        } catch (SQLException exception) {
            getLogger().log(
                    Level.SEVERE,
                    "Could not initialize MCore storage or localization",
                    exception);
            Bukkit.getPluginManager().disablePlugin(this);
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
        services.clear();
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

    /**
     * Returns the shared service registry used by plugins to expose optional
     * APIs without depending on each other at runtime.
     */
    public Services services() {
        return services;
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
