# MCore

**MCore** is the shared core plugin for PiratMC plugins, providing a common SQLite database, permission management, shared localization, an optional service registry, a plugin metrics registry with an HTTP metrics endpoint, and bundled runtime libraries.

MCore also provides JDA 5.3.2 and PacketEvents 2.15.1 (with `adventure-nbt` 5.2.0) to dependent plugins. These libraries and their runtime dependencies are bundled in the MCore JAR; plugins that use them should declare MCore as a hard dependency and use the libraries as compile-only dependencies.

## Features

- **Shared SQLite Database** — A single synchronized database at `plugins/MCore/mcore.db`.
- **Simple Database API** — `execute`, `update`, and `query` helpers with prepared statement binders and result handlers.
- **Player Reputation** — Configurable per-player reputation tracks (`core.reputation()`), for example for different factions. Each track has its own display name, bounds and default value in `config.yml`; values are stored separately per track, used by QDnpc quest rewards and displayed in the DMChat profile screen.
- **Permission Management** — Registers permission nodes and checks player permissions.
- **Plugin Service Registry** — Optional cross-plugin APIs can be registered by contract type and looked up without a hard dependency between plugins.
- **Shared Localization** — One set of translation files in `plugins/MCore/lang/` serves every PiratMC plugin. Each player can choose a personal language with `/language`.
- **Plugin Metrics** — A thread-safe `core.metrics()` registry for counters and gauges contributed by PiratMC plugins.
- **HTTP Metrics Endpoint** — A built-in JSON endpoint (`GET /metrics`) on `127.0.0.1:8765` with optional bearer-token authentication, used by the `PMetric` aggregator and dashboards.
- **Bundled Libraries** — Includes `sqlite-jdbc` 3.47.1.0, JDA 5.3.2, and PacketEvents 2.15.1 (with `adventure-nbt` 5.2.0) in the shadow JAR.

## Requirements

- Paper server compatible with plugin API `26.3`.
- Java 25.

## Permissions

| Permission | Description | Default |
|---|---|---|
| `mcore.language` | Allows viewing and changing the player's language. | `true` (all players) |
| `mcore.language.others` | Allows changing the language of another online player with `/language <code> <player>`. | `op` |

## Commands

| Command | Description | Permission |
|---|---|---|
| `/language` | Shows the player's current language. | `mcore.language` |
| `/language list` | Lists available language codes and names. | `mcore.language` |
| `/language <code>` | Sets the player's personal language. | `mcore.language` |
| `/language <code> <player>` | Sets another online player's language. | `mcore.language.others` |

The command alias is `/lang`. The command itself is not restricted in `plugin.yml`; permissions are checked in the command handler and all responses are localized (including the no-permission message).

## Configuration

On first start MCore creates `plugins/MCore/config.yml`:

```yaml
# Language used for console messages and for players without a personal language.
# Available languages are listed in plugins/MCore/lang/<code>.yml.
# Players can change their personal language with /language <code>.
default-language: en

# Player reputation tracks. Each track is stored separately per player, so
# multiple factions or other reputation types can be configured at once.
reputation:
  # Track used when a quest reward or API call does not specify a track id.
  default-track: default
  tracks:
    default:
      # Name shown in menus and messages; & color codes are supported.
      display-name: "Reputation"
      min: -1500
      max: 1500
      default: 0
    # Add more tracks for factions, cities, guilds, and so on, for example:
    # merchants:
    #   display-name: "Merchants"
    #   min: -1000
    #   max: 1000
    #   default: 0

# JSON metrics endpoint consumed by PMetric.
# Keep the host on 127.0.0.1 unless remote access is explicitly required.
metrics:
  enabled: true
  host: 127.0.0.1
  port: 8765
  # Optional shared secret. When set, clients must send
  # "Authorization: Bearer <token>" or "X-Metrics-Token: <token>".
  token: ""
  # How often the server snapshot is rebuilt, in ticks (20 ticks = 1 second).
  snapshot-interval-ticks: 20
```

`default-language` is used for console messages, for players who have not chosen a personal language, and as a fallback between the player's language and English. It is read once when MCore is enabled; changing it requires a server restart. If the configured language is not available, MCore logs a warning and falls back to `en`, then to the first available language.

Reputation tracks are read from the `reputation` section once when MCore is enabled; changing them requires a server restart. `reputation.default-track` selects the track used when a quest reward or API call omits the track id. Each track has `display-name`, `min`, `max` and `default`; values outside bounds are clamped and missing records use `default`. If the section is absent, the built-in `default` track with the range `-1500..1500` is used. The legacy single-counter table `mcore_player_reputation` is migrated automatically into the default track on startup.

### Metrics endpoint

When `metrics.enabled` is `true`, MCore starts a small HTTP server on `metrics.host:metrics.port` (default `127.0.0.1:8765`):

| Request | Response |
|---|---|
| `GET /metrics` | Cached JSON snapshot (`schema: 1`) with server TPS/MSPT, memory, JVM process stats, worlds, and every installed plugin with its counters and gauges. |
| `GET /health` | `{"status":"ok"}`. |

If `metrics.token` is set, clients must provide it via `Authorization: Bearer <token>`, `X-Metrics-Token: <token>`, or `?token=<token>`; otherwise `401` is returned. The snapshot is rebuilt on the server main thread every `metrics.snapshot-interval-ticks` ticks (20 ticks = 1 second by default), and HTTP requests are served from the cached snapshot. The endpoint has no TLS; keep it on localhost or behind a reverse proxy.

All settings are read once on enable; changing them requires a server restart. Old config files without the `metrics` section use the defaults above.

Example:

```bash
curl -s http://127.0.0.1:8765/metrics
```

Built-in MCore metrics: counters `http.requests`, `http.requests_rejected`, `http.errors`, `language.changes`; gauges `database.size_bytes`, `languages.loaded`. RPGuard, SMClass, CMobs, QDnpc and DMChat report their own counters, gauges and error counters through the same registry; each plugin clears its metrics in `onDisable`.

## Metrics API

```java
// Counters
core.metrics().increment(this, "homes.created");
core.metrics().add(this, "explosion.blocks_protected", blocks);

// Direct gauge value
core.metrics().setGauge(this, "queue.size", queue.size());

// Dynamic gauge, evaluated on the server main thread when a snapshot is built
core.metrics().registerGauge(this, "players.with_class", () -> countOnlineWithClass());

// In onDisable: removes all counters, gauges and gauge suppliers of this plugin
core.metrics().clear(this);
```

Translations are stored in `plugins/MCore/lang/<code>.yml`. MCore ships `lang/en.yml` and `lang/ru.yml` (copied to `plugins/MCore/lang/` if missing); additional `lang/<code>.yml` files are loaded automatically on startup. Every file is shared by all PiratMC plugins and uses one section per plugin namespace; top-level `name` is the display name for `/language list`:

```yaml
name: English
smclass:
  prefix: "&7>>>>> &r"
  class-selected: "&aYou are now a &f%class%&a."
  class-info:
    - "&8&m------------------------"
    - "&f%class% &7(%id%)"
```

Message keys are read from `<namespace>.<key>`; a section may define `prefix` (default `&7>>>>> &r`). Missing keys fall back to `default-language` and then to English. For the bundled `en` and `ru` files, keys missing from the file on disk are filled from the bundled JAR resource of the same language. Optional per-plugin `messages.<key>` / `messages.prefix` entries in plugin configs still override shared keys when a plugin passes its config to `PluginMessages`.

Plugins use the shared `PluginMessages` API via `core.localization().forPlugin(namespace)` or `core.localization().forPlugin(namespace, config)`.

## API

```java
MCore core = MCore.getInstance();

// Permissions
core.permissions().register(this, "example.permission");
boolean allowed = core.permissions().has(player, "example.permission");

// Shared SQLite database
core.database().execute("CREATE TABLE IF NOT EXISTS example (id INTEGER PRIMARY KEY)");
core.database().update("INSERT INTO example (id) VALUES (?)", statement -> {
    statement.setInt(1, 1);
});
core.database().query("SELECT id FROM example", statement -> {
}, results -> {
    while (results.next()) {
        long id = results.getLong("id");
    }
});

// Localization and messages
PluginMessages messages = core.localization().forPlugin("example", getConfig());
messages.send(player, "no-permission");
String language = core.localization().languageOf(player);

// Player reputation tracks (bounds and default values are configured in config.yml)
int reputation = core.reputation().get(player.getUniqueId());
int updated = core.reputation().add(player.getUniqueId(), 10);
int merchants = core.reputation().add(player.getUniqueId(), "merchants", 5);
var track = core.reputation().resolveTrack("merchants");

// Optional cross-plugin API, for example QDnpc publishing a read-only quest journal:
interface ExampleApi {
    String name();
}
ExampleApi service = () -> "example";
core.services().register(ExampleApi.class, service);
Optional<ExampleApi> api = core.services().get(ExampleApi.class);
core.services().unregister(ExampleApi.class, service);
```

Dependent plugins declare `depend: [MCore]` in `plugin.yml` and use the MCore JAR as a `compileOnly` dependency.

## Documentation

Detailed documentation has not been published yet. It is planned to be published on the PiratMC website later.

## Compatibility

- Minecraft server software: Paper
- Platform: Bukkit / Paper plugin API
- Plugin API version: `26.3`
- Storage: SQLite (`plugins/MCore/mcore.db`)
- Localization: shared language files `plugins/MCore/lang/<code>.yml`
- Metrics: built-in JSON HTTP endpoint `GET /metrics` (default `127.0.0.1:8765`) and `core.metrics()` API
- Bundled runtime libraries: `sqlite-jdbc` 3.47.1.0, JDA 5.3.2, PacketEvents 2.15.1 (`adventure-nbt` 5.2.0)
- Developed primarily for the Minecraft and Paper version used by the PiratMC server. Compatibility with other versions is not guaranteed.

## Purpose

MCore exists to keep PiratMC plugins consistent: they share one database, one permission layer, one localization layer, one optional service registry, and common runtime dependencies instead of bundling duplicate drivers and libraries.

## Build

Java 25 and Gradle are required:

```bash
git clone https://github.com/piratmc1/MCore.git
cd MCore
gradle build
```

The shadow JAR is created at `build/libs/MCore-1.0.0.jar` and includes JDA, PacketEvents (with `adventure-nbt`), and `sqlite-jdbc`. Dependent plugins declare `depend: [MCore]` and use JDA or PacketEvents as compile-only dependencies. MCore must be built before dependent plugins.

## License

See the repository's license file for usage and distribution terms.

Created and maintained by Date44.

Copyright (c) 2026 Date44.

Licensed under the GNU General Public License v3.0.
See [LICENSE](LICENSE) for details.
