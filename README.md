# MCore

**MCore** is the shared core plugin for PiratMC plugins, providing a common SQLite database, permission management, and bundled runtime libraries.

MCore also provides JDA 5.3.2 to dependent plugins. JDA and its runtime dependencies are bundled in the MCore JAR; plugins that use JDA should declare MCore as a hard dependency and use JDA as a compile-only dependency.

## Features

- **Shared SQLite Database** — A single synchronized database at `plugins/MCore/mcore.db`.
- **Simple Database API** — `execute`, `update`, and `query` helpers with prepared statement binders and result handlers.
- **Permission Management** — Registers permission nodes and checks player permissions.
- **Bundled Libraries** — Includes `sqlite-jdbc` 3.47.1.0 and JDA 5.3.2 in the shadow JAR.
- **No Configuration Required** — The database is created automatically on first start.

## Requirements

- Paper server compatible with plugin API `26.3`.
- Java 25.

## Configuration

MCore has no configuration file. On startup it creates the shared SQLite database at `plugins/MCore/mcore.db`. Dependent plugins store their tables in this database through `MCore.database()`.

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
```

## Compatibility

- Minecraft server software: Paper
- Platform: Bukkit / Paper plugin API
- Storage: SQLite
- Bundled runtime libraries: `sqlite-jdbc` 3.47.1.0, JDA 5.3.2
- Developed primarily for the Minecraft and Paper version used by the PiratMC server. Compatibility with other versions is not guaranteed.

## Purpose

MCore exists to keep PiratMC plugins consistent: they share one database, one permission layer, and common runtime dependencies instead of bundling duplicate drivers and libraries.

## Build

Java 25 and Gradle are required:

```bash
git clone https://github.com/piratmc1/MCore.git
cd MCore
gradle build
```

The shadow JAR is created at `build/libs/MCore-1.0.0.jar` and includes JDA and `sqlite-jdbc`. Dependent plugins declare `depend: [MCore]` and use JDA as a compile-only dependency.

## License

See the repository's license file for usage and distribution terms.

Created and maintained by Date44.

Copyright (c) 2026 Date44.

Licensed under the GNU General Public License v3.0.
See [LICENSE](LICENSE) for details.
