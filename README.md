# MCore

**MCore** is the shared core plugin for PiratMC plugins, providing a common SQLite database, permission management, and bundled runtime libraries.

MCore also provides JDA 5.3.2 and PacketEvents 2.15.1 (with `adventure-nbt` 5.2.0) to dependent plugins. These libraries and their runtime dependencies are bundled in the MCore JAR; plugins that use them should declare MCore as a hard dependency and use the libraries as compile-only dependencies.

## Features

- **Shared SQLite Database** — A single synchronized database at `plugins/MCore/mcore.db`.
- **Simple Database API** — `execute`, `update`, and `query` helpers with prepared statement binders and result handlers.
- **Permission Management** — Registers permission nodes and checks player permissions.
- **Shared Localization** — One set of translation files in `plugins/MCore/lang/` serves every PiratMC plugin. Each player can choose a personal language with `/language`.
- **Bundled Libraries** — Includes `sqlite-jdbc` 3.47.1.0, JDA 5.3.2, and PacketEvents 2.15.1 (with `adventure-nbt` 5.2.0) in the shadow JAR.

## Requirements

- Paper server compatible with plugin API `26.3`.
- Java 25.

## Permissions

| Permission | Description |
|---|---|
| `mcore.language` | Allows viewing and changing the player's language. Enabled for all players by default. |
| `mcore.language.others` | Allows changing the language of another online player with `/language <code> <player>`. Operators only by default. |

## Commands

| Command | Description | Permission |
|---|---|---|
| `/language` | Shows the player's current language. | `mcore.language` |
| `/language list` | Lists available language codes and names. | `mcore.language` |
| `/language <code>` | Sets the player's personal language. | `mcore.language` |
| `/language <code> <player>` | Sets another online player's language. | `mcore.language.others` |

The command alias is `/lang`.

## Configuration

On first start MCore creates `plugins/MCore/config.yml`:

```yaml
default-language: en
```

`default-language` is used for console messages and for players who have not chosen a personal language. Player choices are stored in the shared database.

Translations are stored in `plugins/MCore/lang/<code>.yml`. MCore ships `lang/en.yml` and `lang/ru.yml`; additional files are loaded automatically. Every file is shared by all PiratMC plugins and uses one section per plugin:

```yaml
name: English
smclass:
  prefix: "&7>>>>> &r"
  class-selected: "&aYou are now a &f%class%&a."
```

Missing keys fall back to `default-language` and then to English. Optional per-plugin `messages` sections in plugin configs still override shared keys for backward compatibility. Plugins use the shared `PluginMessages` API via `core.localization().forPlugin(namespace, config)`; see [`docs/localization.md`](docs/localization.md) for the localization rules and the guide for new plugins.

## API

```java
MCore core = MCore.getInstance();

core.permissions().register(this, "example.permission");
boolean allowed = core.permissions().has(player, "example.permission");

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

PluginMessages messages = core.localization().forPlugin("example", getConfig());
messages.send(player, "no-permission");
String language = core.localization().languageOf(player);
```

## Compatibility

- Minecraft server software: Paper
- Platform: Bukkit / Paper plugin API
- Storage: SQLite
- Localization: shared language files `plugins/MCore/lang/<code>.yml`
- Bundled runtime libraries: `sqlite-jdbc` 3.47.1.0, JDA 5.3.2, PacketEvents 2.15.1 (`adventure-nbt` 5.2.0)
- Developed primarily for the Minecraft and Paper version used by the PiratMC server. Compatibility with other versions is not guaranteed.

## Purpose

MCore exists to keep PiratMC plugins consistent: they share one database, one permission layer, one localization layer, and common runtime dependencies instead of bundling duplicate drivers and libraries.

## Build

Java 25 and Gradle are required:

```bash
git clone https://github.com/piratmc1/MCore.git
cd MCore
gradle build
```

The shadow JAR is created at `build/libs/MCore-1.0.0.jar` and includes JDA, PacketEvents (with `adventure-nbt`), and `sqlite-jdbc`. Dependent plugins declare `depend: [MCore]` and use JDA or PacketEvents as compile-only dependencies.

## License

See the repository's license file for usage and distribution terms.

Created and maintained by Date44.

Copyright (c) 2026 Date44.

Licensed under the GNU General Public License v3.0.
See [LICENSE](LICENSE) for details.
