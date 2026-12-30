# MCore

**MCore** is the shared core plugin for PiratMC plugins, providing a common SQLite database, permission management, shared localization, an optional service registry, and bundled runtime libraries.

MCore also provides JDA 5.3.2 and PacketEvents 2.15.1 (with `adventure-nbt` 5.2.0) to dependent plugins. These libraries and their runtime dependencies are bundled in the MCore JAR; plugins that use them should declare MCore as a hard dependency and use the libraries as compile-only dependencies.

## Features

- **Shared SQLite Database** — A single synchronized database at `plugins/MCore/mcore.db`.
- **Simple Database API** — `execute`, `update`, and `query` helpers with prepared statement binders and result handlers.
- **Permission Management** — Registers permission nodes and checks player permissions.
- **Plugin Service Registry** — Optional cross-plugin APIs can be registered by contract type and looked up without a hard dependency between plugins.
- **Shared Localization** — One set of translation files in `plugins/MCore/lang/` serves every PiratMC plugin. Each player can choose a personal language with `/language`.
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
```

`default-language` is used for console messages, for players who have not chosen a personal language, and as a fallback between the player's language and English. It is read once when MCore is enabled; changing it requires a server restart. If the configured language is not available, MCore logs a warning and falls back to `en`, then to the first available language.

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

Message keys are read from `<namespace>.<key>`; a section may define `prefix` (default `&7>>>>> &r`). Missing keys fall back to `default-language` and then to English. For the bundled `en` and `ru` files, keys missing from the file on disk are filled from the bundled JAR resource of the same language. Optional per-plugin `messages.<key>` / `messages.prefix` entries in plugin configs still override shared keys when a plugin passes its config to `PluginMessages`; see [`docs/configuration.md`](docs/configuration.md) for details.

Plugins use the shared `PluginMessages` API via `core.localization().forPlugin(namespace)` or `core.localization().forPlugin(namespace, config)`; see [`docs/localization.md`](docs/localization.md) for the localization rules and the guide for new plugins.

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

// Optional cross-plugin API, for example QDnpc publishing a read-only quest journal:
interface ExampleApi {
    String name();
}
ExampleApi service = () -> "example";
core.services().register(ExampleApi.class, service);
Optional<ExampleApi> api = core.services().get(ExampleApi.class);
core.services().unregister(ExampleApi.class, service);
```

Full API reference (Russian): [`docs/api.md`](docs/api.md). Usage examples: [`docs/examples.md`](docs/examples.md). Dependent plugins declare `depend: [MCore]` in `plugin.yml` and use the MCore JAR as a `compileOnly` dependency.

## Documentation

Detailed project documentation (in Russian):

- [`docs/architecture.md`](docs/architecture.md) — structure, components, lifecycle, threads, database schema, packaging.
- [`docs/api.md`](docs/api.md) — public classes, method signatures, exceptions, service lifecycle, API limitations.
- [`docs/configuration.md`](docs/configuration.md) — `config.yml`, `lang/*.yml`, fallback rules, `messages.*` overrides.
- [`docs/features.md`](docs/features.md) — features, `/language`, services, user scenarios, limitations.
- [`docs/examples.md`](docs/examples.md) — SQL, localization, service, and permission examples.
- [`docs/localization.md`](docs/localization.md) — localization rules and checklist for new plugins.
- [`docs/decisions.md`](docs/decisions.md) — architecture decisions and their rationale.
- [`docs/progress.md`](docs/progress.md) — current development state and known limitations.

## Compatibility

- Minecraft server software: Paper
- Platform: Bukkit / Paper plugin API
- Plugin API version: `26.3`
- Storage: SQLite (`plugins/MCore/mcore.db`)
- Localization: shared language files `plugins/MCore/lang/<code>.yml`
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
