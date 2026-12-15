package com.date44.mCore;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public final class MCore extends JavaPlugin {
    private static final String DATABASE_FILE_NAME = "mcore.db";
    private static final String SQLITE_JDBC_PREFIX = "jdbc:sqlite:";

    private static MCore instance;

    private final Permissions permissions = new Permissions();
    private Database database;

    @Override
    public void onEnable() {
        instance = this;
        try {
            database = new Database(new File(getDataFolder(), DATABASE_FILE_NAME));
            getLogger().info("MCore enabled.");
        } catch (SQLException exception) {
            getLogger().severe("Could not open shared SQLite database: " + exception.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (database != null) {
            database.close();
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

    public static final class Permissions {
        public void register(Plugin owner, String... nodes) {
            for (String node : nodes) {
                if (Bukkit.getPluginManager().getPermission(node) == null) {
                    Bukkit.getPluginManager().addPermission(new Permission(node));
                }
            }
        }

        public boolean has(Player player, String node) {
            return player.hasPermission(node);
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
            if (!parentDirectory.exists() && !parentDirectory.mkdirs()) {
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
                Bukkit.getLogger().warning(
                        "Could not close MCore SQLite database: " + exception.getMessage());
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
