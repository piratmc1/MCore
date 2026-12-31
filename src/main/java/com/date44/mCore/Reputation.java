package com.date44.mCore;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.sql.SQLException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Shared per-player reputation tracks stored in the MCore SQLite database.
 * Track ids, bounds, default values and display names are configured in
 * MCore config.yml under the "reputation" section.
 */
public final class Reputation {
    public static final int MIN_VALUE = -1500;
    public static final int MAX_VALUE = 1500;
    public static final String DEFAULT_TRACK_ID = "default";
    private static final String DEFAULT_TRACK_NAME = "Reputation";

    private static final String CREATE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS mcore_player_reputations (
                player_uuid TEXT NOT NULL,
                track_id TEXT NOT NULL,
                value INTEGER NOT NULL,
                PRIMARY KEY (player_uuid, track_id)
            )
            """;
    private static final String SELECT_SQL = """
            SELECT value FROM mcore_player_reputations
            WHERE player_uuid = ? AND track_id = ?
            """;
    private static final String UPSERT_SQL = """
            INSERT INTO mcore_player_reputations (player_uuid, track_id, value)
            VALUES (?, ?, ?)
            ON CONFLICT(player_uuid, track_id) DO UPDATE SET value = excluded.value
            """;
    private static final String LEGACY_TABLE_EXISTS_SQL = """
            SELECT 1 FROM sqlite_master
            WHERE type = 'table' AND name = 'mcore_player_reputation'
            """;
    private static final String MIGRATE_LEGACY_SQL = """
            INSERT OR IGNORE INTO mcore_player_reputations (player_uuid, track_id, value)
            SELECT player_uuid, ?, value FROM mcore_player_reputation
            """;

    private final MCore.Database database;
    private final Map<String, Track> tracks;
    private final List<Track> trackList;
    private final Track defaultTrack;

    Reputation(MCore.Database database, FileConfiguration config, Logger logger) throws SQLException {
        this.database = database;
        Map<String, Track> loadedTracks = loadTracks(config, logger);
        this.tracks = Collections.unmodifiableMap(loadedTracks);
        this.trackList = List.copyOf(loadedTracks.values());
        this.defaultTrack = resolveDefaultTrack(config, loadedTracks, logger);
        database.execute(CREATE_TABLE_SQL);
        migrateLegacyTable();
    }

    private static Map<String, Track> loadTracks(FileConfiguration config, Logger logger) {
        Map<String, Track> loaded = new LinkedHashMap<>();
        ConfigurationSection section = config.getConfigurationSection("reputation.tracks");
        if (section != null) {
            for (String rawId : section.getKeys(false)) {
                String id = normalizeTrackId(rawId);
                if (id.isEmpty()) {
                    logger.warning("reputation.tracks contains an empty track id; skipped.");
                    continue;
                }
                if (loaded.containsKey(id)) {
                    logger.warning("Duplicate reputation track id '" + id + "' was skipped.");
                    continue;
                }
                ConfigurationSection trackSection = section.getConfigurationSection(rawId);
                if (trackSection == null) {
                    logger.warning("reputation.tracks." + rawId + " must be a section; skipped.");
                    continue;
                }
                String displayName = trackSection.getString("display-name", "");
                if (displayName == null || displayName.isBlank()) {
                    displayName = id;
                }
                int min = trackSection.getInt("min", MIN_VALUE);
                int max = trackSection.getInt("max", MAX_VALUE);
                if (min > max) {
                    logger.warning("reputation.tracks." + rawId + " has min > max; using "
                            + MIN_VALUE + ".." + MAX_VALUE + ".");
                    min = MIN_VALUE;
                    max = MAX_VALUE;
                }
                int defaultValue = trackSection.getInt("default", 0);
                if (defaultValue < min || defaultValue > max) {
                    int fallback = clampValue(defaultValue, min, max);
                    logger.warning("reputation.tracks." + rawId + ".default " + defaultValue
                            + " is outside " + min + ".." + max + "; using " + fallback + ".");
                    defaultValue = fallback;
                }
                loaded.put(id, new Track(id, displayName, min, max, defaultValue));
            }
        }
        if (loaded.isEmpty()) {
            if (section != null) {
                logger.warning("No valid reputation tracks configured; using the built-in default track.");
            }
            loaded.put(DEFAULT_TRACK_ID, new Track(
                    DEFAULT_TRACK_ID,
                    DEFAULT_TRACK_NAME,
                    MIN_VALUE,
                    MAX_VALUE,
                    0));
        }
        return loaded;
    }

    private static Track resolveDefaultTrack(
            FileConfiguration config,
            Map<String, Track> loaded,
            Logger logger) {
        String configured = config.getString("reputation.default-track", DEFAULT_TRACK_ID);
        String id = normalizeTrackId(configured);
        Track track = loaded.get(id);
        if (track != null) {
            return track;
        }
        String fallbackId = loaded.containsKey(DEFAULT_TRACK_ID)
                ? DEFAULT_TRACK_ID
                : loaded.keySet().iterator().next();
        if (config.contains("reputation") || !DEFAULT_TRACK_ID.equals(id)) {
            logger.warning("reputation.default-track '" + configured
                    + "' is not configured; using '" + fallbackId + "'.");
        }
        return loaded.get(fallbackId);
    }

    private void migrateLegacyTable() throws SQLException {
        boolean[] exists = {false};
        database.query(LEGACY_TABLE_EXISTS_SQL, statement -> {
        }, results -> exists[0] = results.next());
        if (!exists[0]) {
            return;
        }
        database.update(MIGRATE_LEGACY_SQL, statement ->
                statement.setString(1, defaultTrack.id()));
        database.execute("DROP TABLE mcore_player_reputation");
    }

    public static int clamp(long value) {
        return clampValue(value, MIN_VALUE, MAX_VALUE);
    }

    public static int clamp(Track track, long value) {
        Objects.requireNonNull(track, "track");
        return track.clamp(value);
    }

    public List<Track> tracks() {
        return trackList;
    }

    public Track defaultTrack() {
        return defaultTrack;
    }

    public Optional<Track> track(String trackId) {
        String id = normalizeTrackId(trackId);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(tracks.get(id));
    }

    public Track resolveTrack(String trackId) {
        String id = normalizeTrackId(trackId);
        Track track = id.isEmpty() ? defaultTrack : tracks.get(id);
        if (track == null) {
            throw new IllegalArgumentException("Unknown reputation track: " + trackId);
        }
        return track;
    }

    /**
     * Returns the player's reputation on the default track.
     */
    public synchronized int get(UUID playerId) throws SQLException {
        return get(playerId, defaultTrack.id());
    }

    /**
     * Returns the player's reputation on the specified track, or the track's
     * default value when no value has been stored yet.
     */
    public synchronized int get(UUID playerId, String trackId) throws SQLException {
        Objects.requireNonNull(playerId, "playerId");
        Track track = resolveTrack(trackId);
        int[] value = {track.defaultValue()};
        database.query(
                SELECT_SQL,
                statement -> {
                    statement.setString(1, playerId.toString());
                    statement.setString(2, track.id());
                },
                results -> {
                    if (results.next()) {
                        value[0] = track.clamp(results.getLong("value"));
                    }
                });
        return value[0];
    }

    /**
     * Adds {@code delta} to the player's reputation on the default track.
     */
    public synchronized int add(UUID playerId, int delta) throws SQLException {
        return add(playerId, defaultTrack.id(), delta);
    }

    /**
     * Adds {@code delta} to the player's reputation on the specified track.
     */
    public synchronized int add(UUID playerId, String trackId, int delta) throws SQLException {
        Track track = resolveTrack(trackId);
        return setInternal(playerId, track, (long) get(playerId, track.id()) + delta);
    }

    /**
     * Sets the player's reputation on the default track.
     */
    public synchronized int set(UUID playerId, long value) throws SQLException {
        return set(playerId, defaultTrack.id(), value);
    }

    /**
     * Sets the player's reputation on the specified track.
     */
    public synchronized int set(UUID playerId, String trackId, long value) throws SQLException {
        return setInternal(playerId, resolveTrack(trackId), value);
    }

    private int setInternal(UUID playerId, Track track, long value) throws SQLException {
        Objects.requireNonNull(playerId, "playerId");
        int clamped = track.clamp(value);
        database.update(UPSERT_SQL, statement -> {
            statement.setString(1, playerId.toString());
            statement.setString(2, track.id());
            statement.setInt(3, clamped);
        });
        return clamped;
    }

    private static int clampValue(long value, int min, int max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return (int) value;
    }

    private static String normalizeTrackId(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    }

    public record Track(String id, String displayName, int min, int max, int defaultValue) {
        public Track {
            id = normalizeTrackId(id);
            if (id.isEmpty()) {
                throw new IllegalArgumentException("Reputation track id must not be empty");
            }
            displayName = displayName == null || displayName.isBlank() ? id : displayName;
            if (min > max) {
                throw new IllegalArgumentException("Reputation track min must not exceed max");
            }
            if (defaultValue < min || defaultValue > max) {
                throw new IllegalArgumentException("Reputation default value must be within bounds");
            }
        }

        public int clamp(long value) {
            return clampValue(value, min, max);
        }
    }
}
