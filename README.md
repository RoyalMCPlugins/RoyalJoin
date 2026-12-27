# RoyalJoin

Keeps items in players' hotbars that run a command when clicked, such as a menu item. By default this is a nether star in slot 9 that runs `/menu`, which another plugin has to provide.

- Any number of items, each with its own slot, look, permission and worlds.
- Commands, messages and sounds for each kind of click.
- Different items per world, also by name pattern.
- Items can't be dropped or stored, and never drop on death.
- Click limits against auto-clickers.

## Requirements

Paper 26.2 or newer and Java 25. PlaceholderAPI and RoyalSkyblock are optional.

## Documentation

https://royalmcplugins.github.io/plugins/royaljoin/

Setup, item settings, commands and solutions to common problems.

## Download

https://github.com/RoyalMCPlugins/RoyalJoin/releases

## Building

Needs JDK 25 and Maven.

```bash
mvn clean package
```

The jar is `target/RoyalJoin.jar`.

Tests with a real client are described in [qa/player-harness](qa/player-harness/README.md).

## License

MIT, see [LICENSE](LICENSE).
