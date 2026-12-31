package com.date44.mCore;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Shared localization for all PiratMC plugins.
 *
 * <p>Translations live in {@code plugins/MCore/lang/<code>.yml} and are shared
 * by every plugin. Each translation file contains namespaced sections such as
 * {@code smclass}, {@code cmobs}, {@code dmchat} and {@code mcore}. Personal
 * player languages are stored in the shared SQLite database.
 */
public final class Localization {
    private static final LegacyComponentSerializer SERIALIZER =
            LegacyComponentSerializer.legacyAmpersand();
    private static final String LANGUAGE_DIRECTORY_NAME = "lang";
    private static final String LANGUAGE_FILE_SUFFIX = ".yml";
    private static final String RESOURCE_PATH_PREFIX = "lang/";
    private static final String LANGUAGE_NAME_KEY = "name";
    private static final String PREFIX_KEY_SUFFIX = ".prefix";
    private static final String DEFAULT_PREFIX = "&7>>>>> &r";
    private static final String FALLBACK_LANGUAGE = "en";
    private static final String DEFAULT_LANGUAGE_CONFIG_PATH = "default-language";
    private static final List<String> BUNDLED_LANGUAGES = List.of("en", "ru");

    private static final String CREATE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS mcore_player_languages (
                player_uuid TEXT PRIMARY KEY,
                language TEXT NOT NULL
            )
            """;
    private static final String SELECT_ALL_SQL =
            "SELECT player_uuid, language FROM mcore_player_languages";
    private static final String UPSERT_SQL = """
            INSERT INTO mcore_player_languages (player_uuid, language)
            VALUES (?, ?)
            ON CONFLICT(player_uuid) DO UPDATE SET language = excluded.language
            """;

    private final MCore plugin;
    private final MCore.Database database;
    private final Logger logger;
    private final Map<String, YamlConfiguration> translations = new HashMap<>();
    private final Map<UUID, String> playerLanguages = new ConcurrentHashMap<>();
    private final String defaultLanguage;

    public Localization(MCore plugin, MCore.Database database) throws SQLException {
        this.plugin = plugin;
        this.database = database;
        this.logger = plugin.getLogger();
        File languageDirectory = new File(plugin.getDataFolder(), LANGUAGE_DIRECTORY_NAME);
        saveBundledLanguages(plugin, languageDirectory);
        loadTranslations(languageDirectory);
        this.defaultLanguage = resolveDefaultLanguage(plugin);
        initializeStorage();
    }

    public String defaultLanguage() {
        return defaultLanguage;
    }

    public PluginMessages forPlugin(String namespace) {
        return new PluginMessages(this, namespace, null);
    }

    public PluginMessages forPlugin(String namespace, FileConfiguration overrides) {
        return new PluginMessages(this, namespace, overrides);
    }

    public Set<String> languages() {
        return Collections.unmodifiableSet(new TreeSet<>(translations.keySet()));
    }

    public boolean isKnownLanguage(String code) {
        return translations.containsKey(normalize(code));
    }

    public String languageName(String code) {
        String normalized = normalize(code);
        String name = lookup(normalized, LANGUAGE_NAME_KEY);
        return name == null || name.isBlank() ? normalized : name;
    }

    public String languageOf(CommandSender receiver) {
        if (receiver instanceof Player player) {
            return languageOf(player.getUniqueId());
        }
        return defaultLanguage;
    }

    public String languageOf(UUID playerId) {
        String language = playerLanguages.get(playerId);
        if (language == null || !translations.containsKey(language)) {
            return defaultLanguage;
        }
        return language;
    }

    public void setLanguage(UUID playerId, String code) throws SQLException {
        String normalized = normalize(code);
        if (!translations.containsKey(normalized)) {
            throw new IllegalArgumentException("Unknown language: " + code);
        }
        database.update(UPSERT_SQL, statement -> {
            statement.setString(1, playerId.toString());
            statement.setString(2, normalized);
        });
        playerLanguages.put(playerId, normalized);
        plugin.metrics().increment(plugin, "language.changes");
    }

    public Component prefix(CommandSender receiver, String namespace) {
        return prefix(languageOf(receiver), namespace);
    }

    public Component prefix(String language, String namespace) {
        String configured = lookup(language, namespace + PREFIX_KEY_SUFFIX);
        return color(configured == null ? DEFAULT_PREFIX : configured);
    }

    public Component message(CommandSender receiver, String namespace, String key, String... placeholders) {
        return message(languageOf(receiver), namespace, key, placeholders);
    }

    public Component message(String language, String namespace, String key, String... placeholders) {
        return color(text(language, namespace, key, placeholders));
    }

    public List<Component> lines(CommandSender receiver, String namespace, String key, String... placeholders) {
        return lines(languageOf(receiver), namespace, key, placeholders);
    }

    public List<Component> lines(String language, String namespace, String key, String... placeholders) {
        List<String> configuredLines = lookupList(language, messagePath(namespace, key));
        List<Component> components = new ArrayList<>(configuredLines.size());
        for (String line : configuredLines) {
            components.add(color(applyPlaceholders(line, placeholders)));
        }
        return List.copyOf(components);
    }

    public String text(CommandSender receiver, String namespace, String key, String... placeholders) {
        return text(languageOf(receiver), namespace, key, placeholders);
    }

    public String text(String language, String namespace, String key, String... placeholders) {
        String message = lookup(language, messagePath(namespace, key));
        return applyPlaceholders(message == null ? "" : message, placeholders);
    }

    public void send(CommandSender receiver, String namespace, String key, String... placeholders) {
        String language = languageOf(receiver);
        receiver.sendMessage(prefix(language, namespace).append(message(language, namespace, key, placeholders)));
    }

    public void sendLines(CommandSender receiver, String namespace, String key, String... placeholders) {
        for (Component line : lines(receiver, namespace, key, placeholders)) {
            receiver.sendMessage(line);
        }
    }

    private void saveBundledLanguages(MCore plugin, File languageDirectory) {
        if (!languageDirectory.exists() && !languageDirectory.mkdirs()) {
            logger.warning("Could not create the language directory " + languageDirectory);
        }
        for (String code : BUNDLED_LANGUAGES) {
            File target = new File(languageDirectory, code + LANGUAGE_FILE_SUFFIX);
            if (!target.exists()) {
                plugin.saveResource(RESOURCE_PATH_PREFIX + code + LANGUAGE_FILE_SUFFIX, false);
            }
        }
    }

    private void loadTranslations(File languageDirectory) {
        File[] files = languageDirectory.listFiles(
                (directory, name) -> name.endsWith(LANGUAGE_FILE_SUFFIX));
        if (files == null) {
            return;
        }
        for (File file : files) {
            String code = normalize(stripExtension(file.getName()));
            YamlConfiguration configuration = YamlConfiguration.loadConfiguration(file);
            applyBundledDefaults(code, configuration);
            translations.put(code, configuration);
        }
        if (translations.isEmpty()) {
            logger.warning("No language files were found in " + languageDirectory);
        }
    }

    private void applyBundledDefaults(String code, YamlConfiguration configuration) {
        try (InputStream stream = MCore.class.getClassLoader().getResourceAsStream(
                RESOURCE_PATH_PREFIX + code + LANGUAGE_FILE_SUFFIX)) {
            if (stream == null) {
                return;
            }
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            configuration.setDefaults(defaults);
        } catch (IOException exception) {
            logger.warning("Could not read bundled defaults for language '" + code + "': "
                    + exception.getMessage());
        }
    }

    private String resolveDefaultLanguage(MCore plugin) {
        String configured = normalize(plugin.getConfig().getString(
                DEFAULT_LANGUAGE_CONFIG_PATH, FALLBACK_LANGUAGE));
        if (translations.containsKey(configured)) {
            return configured;
        }
        logger.warning("Default language '" + configured
                + "' is not available. Falling back to a bundled language.");
        if (translations.containsKey(FALLBACK_LANGUAGE)) {
            return FALLBACK_LANGUAGE;
        }
        return translations.keySet().stream().findFirst().orElse(FALLBACK_LANGUAGE);
    }

    private void initializeStorage() throws SQLException {
        database.execute(CREATE_TABLE_SQL);
        database.query(SELECT_ALL_SQL, statement -> { }, results -> {
            while (results.next()) {
                UUID playerId;
                try {
                    playerId = UUID.fromString(results.getString("player_uuid"));
                } catch (IllegalArgumentException exception) {
                    continue;
                }
                String language = normalize(results.getString("language"));
                if (translations.containsKey(language)) {
                    playerLanguages.put(playerId, language);
                }
            }
        });
    }

    private String lookup(String language, String path) {
        String value = stringFrom(language, path);
        if (value != null) {
            return value;
        }
        if (!defaultLanguage.equals(language)) {
            value = stringFrom(defaultLanguage, path);
            if (value != null) {
                return value;
            }
        }
        if (!FALLBACK_LANGUAGE.equals(language) && !FALLBACK_LANGUAGE.equals(defaultLanguage)) {
            return stringFrom(FALLBACK_LANGUAGE, path);
        }
        return null;
    }

    private List<String> lookupList(String language, String path) {
        List<String> lines = listFrom(language, path);
        if (!lines.isEmpty()) {
            return lines;
        }
        if (!defaultLanguage.equals(language)) {
            lines = listFrom(defaultLanguage, path);
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        if (!FALLBACK_LANGUAGE.equals(language) && !FALLBACK_LANGUAGE.equals(defaultLanguage)) {
            return listFrom(FALLBACK_LANGUAGE, path);
        }
        return List.of();
    }

    private String stringFrom(String language, String path) {
        YamlConfiguration configuration = translations.get(language);
        if (configuration == null) {
            return null;
        }
        return configuration.getString(path);
    }

    private List<String> listFrom(String language, String path) {
        YamlConfiguration configuration = translations.get(language);
        if (configuration == null) {
            return List.of();
        }
        return configuration.getStringList(path);
    }

    private static String messagePath(String namespace, String key) {
        return namespace + "." + key;
    }

    private static String normalize(String code) {
        return code == null ? "" : code.trim().toLowerCase(Locale.ROOT);
    }

    private static String stripExtension(String fileName) {
        int suffixStart = fileName.length() - LANGUAGE_FILE_SUFFIX.length();
        return fileName.substring(0, suffixStart);
    }

    static Component color(String message) {
        return SERIALIZER.deserialize(message);
    }

    static String applyPlaceholders(String message, String... placeholders) {
        String result = message;
        for (int index = 0; index + 1 < placeholders.length; index += 2) {
            result = result.replace(placeholders[index], placeholders[index + 1]);
        }
        return result;
    }
}
