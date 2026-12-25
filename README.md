# RoyalJoin

Pins items to players' hotbar slots. Clicking one runs a command — usually to open a menu, so players
don't have to remember commands.

Out of the box: a nether star in the far-right hotbar slot that runs `/menu`. Everything about that —
the slot, the item, its name and lore, the command, which worlds it appears in — is config.

`/menu` is not supplied by RoyalJoin. Install a menu plugin that registers that command, or change
`items.menu.command` to a command your server already provides.

Part of the Royal plugin suite, but deliberately independent of it: the command it runs is just a
command, so it works the same whether that opens a menu from this suite, another plugin's GUI, or a
warp.

---

## Installation

1. Stop the server and place the RoyalJoin jar in the server's `plugins/` directory.
2. Start the server once. RoyalJoin creates `plugins/RoyalJoin/config.yml`, `messages.yml` and
   `plugins/RoyalJoin/worlds/_example.yml`.
3. Edit `config.yml` and, if needed, add per-world files under `plugins/RoyalJoin/worlds/`.
4. Run `/royaljoin reload` after configuration-only changes. Restart the server after replacing the
   jar or changing installed dependencies.

[PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) is optional. When it is
installed and enabled, PlaceholderAPI placeholders in item names, lore and commands are resolved.
Without it, RoyalJoin still runs, but those placeholder strings remain unchanged. RoyalJoin's own
`%player%` command placeholder does not require PlaceholderAPI.

### If the menu item does not appear or `/menu` does nothing

1. Check the startup log for RoyalJoin configuration warnings and confirm the plugin is enabled.
2. Confirm the player is in an allowed world, has the item's configured `permission`, and has room
   for an item already occupying the configured slot to be moved.
3. Run the configured command directly as the player. For the default `menu` command, confirm another
   enabled plugin actually registers `/menu`.
4. After correcting configuration, run `/royaljoin reload`; after installing or replacing a plugin
   jar, restart the server.

---

## Configuration

### `config.yml`

```yaml
items:
  menu:                       # the key is this item's id
    slot: 9                   # hotbar position, 1-9 left to right
    material: NETHER_STAR
    name: "&6&lMenu"
    lore:
      - "&7Right-click to open the menu."
    command: "menu"           # no leading slash; %player% becomes their name
    as-console: false         # true runs it from console, for commands players can't use
    click: right              # right, left, or either
    permission: ""            # empty gives it to everyone; re-checked on every click
    worlds: []                # empty means every world
    world-mode: blacklist     # blacklist = all except those listed; whitelist = only those
    locked: true              # true pins it to its slot; false lets players move it within their inventory
    glow: false
    priority: 0               # only matters when two items share a slot; higher wins
    open-blocks: false        # true: right-clicking a chest or door opens it instead of running the command
    cooldown-seconds: 0       # time between two uses of this item, on top of the rate limit
    refresh-seconds: 0        # how often to update placeholders in name and lore; 0 = only when applied
```

Names and lore take `&` colour codes and `&#rrggbb` hex colours.

Add more entries under `items:` for more items.

New settings are added to `config.yml` at startup after an update, with their comments. Your own lines are not changed,
and the file from before is kept next to it as `config.yml.bak-<date>`. Nothing is
ever added under `items:`.

#### Several actions, or one per click

```yaml
    clicks:
      right: ["menu"]
      left:
        - "[sound] minecraft:ui.button.click 1 1.2"
        - "[message] &7Opening your profile..."
        - "profile"
      shift-right: ["[console] kit give %player% daily"]
```

`right`, `left`, `shift-right` and `shift-left` each take one line or a list, run in order. A line is a
command (run as `as-console` says) unless it starts with `[player]`, `[console]`, `[message]` or
`[sound]`. A shift click without its own entry does the same as the plain one. `command` and `click`
still work, alone or together with `clicks`; where both set the same click, `clicks` wins.

#### Heads and item models

```yaml
    material: PLAYER_HEAD
    skull-owner: "%player%"   # each player sees their own head; a fixed name works too
```

For a custom head use `texture:` with the base64 value or the `textures.minecraft.net` address that head
sites give. `item-model: "namespace:path"` shows any item model from your resource pack or from vanilla,
on any material. `custom-model-data` still works.

### Per-world items — `worlds/<world>.yml`

`config.yml` is the catch-all: its items apply in every world, which is all most servers need. A world
only needs a file when it wants something different.

Name the file after the world — `farm.yml` for a world called `farm` — and it takes over there:

```yaml
inherit-default: false        # false replaces the config.yml items for this world
                              # true  gives the config.yml items PLUS these

items:
  farm-menu:
    slot: 9
    material: COMPASS
    name: "&aFarming Menu"
    command: "farmmenu"
```

Anything without a file of its own falls back to `config.yml`, so a hub, an end world and dynamically
named worlds all work with no configuration. Files starting with `_` are examples and ignored.

Two ways to scope an item, worth choosing deliberately:

- **`worlds:` on an item in `config.yml`** — one shared item, hidden in (or limited to) named worlds
- **`worlds/<world>.yml`** — a whole different set for that world

`*` stands for any text in a world name, so worlds that don't exist yet can be covered. In an item's
`worlds:` list, `island_*` matches every world whose name starts with `island_`. A world file can list the
worlds it is for instead of being named after one:

```yaml
# worlds/islands.yml
worlds: ["island_*"]
inherit-default: false
items: ...
```

If several files fit a world, the file named after it wins, then one that lists its exact name, then one
with a matching pattern. Among equals the first file by name wins.

### Rate limiting

```yaml
cooldown:
  between-uses-ms: 400        # minimum gap between activations
  spam-threshold: 6           # this many uses...
  spam-window-ms: 3000        # ...inside this window trips a lockout
  lockout-seconds: 5          # clicks ignored for this long
  message: "&cEasy — that's on cooldown for %seconds%s."
```

Two stages, because one isn't enough: a plain delay doesn't stop an auto-clicker, it just paces it at
exactly the delay. The burst guard catches that pattern and stops it for a few seconds.

The message is sent **once**, when the lockout starts — messaging every blocked click would turn an
auto-clicker into chat spam, which is worse than what's being prevented. Set it to `""` for silence.
Ordinary use never accumulates toward a lockout: the window slides, counting only the uses inside
the last `spam-window-ms`.

---

## Commands

```text
/royaljoin reload                 Reload config and per-world files, and refresh everyone online
/royaljoin refresh [player|all]   Hand out the items again and update their placeholders
/royaljoin toggle                 Hide or show your own items (needs settings.allow-toggle: true)
```

The command's own output is in `messages.yml`. A line missing from your copy uses the plugin's built-in default.

Alias: `/rj`.

## Permissions

```text
royaljoin.admin    default: op         /royaljoin reload, /royaljoin refresh
royaljoin.toggle   default: everyone   /royaljoin toggle, where allow-toggle is on
```

---

## Behaviour worth knowing

**Inventory refreshes are planned before the live inventory is changed.** The plan removes old
RoyalJoin-tagged items, places the newly configured items, and relocates ordinary items displaced
from configured slots. If every displaced ordinary item cannot fit, the refresh is rejected and the
inventory remains unchanged, including the old tagged items. This rollback behavior has been tested
with a full inventory and a metadata-rich old tagged item; still test representative inventories on
a staging server and keep backups.

**Items are re-applied on join, respawn, world change and RoyalSkyblock profile switch.** When planning a re-apply, RoyalJoin removes
its old items from the proposed result, wherever they ended up. The live inventory is replaced only
after the whole plan succeeds. So duplicates can't accumulate, and changing a slot in config doesn't
leave the old copy behind. World change matters more than it looks: it's also what fires when another
plugin moves a player between worlds, so items survive things this plugin knows nothing about.

**Permission and world are checked at the click, too.** A player who loses an item's permission
mid-session — an expired rank, say — can't keep using it; the click takes it back instead.

**Items never drop on death.** They're taken out of the death drops before grave or death-chest
plugins see them, and respawning hands out a fresh copy. (The old `keep-on-death` option is no longer
read — leaving it in your config does nothing.)

**Items never leave the player's inventory.** `locked: false` only lets players rearrange an item within
their own inventory and off-hand. Whatever `locked` says, it can't be dropped, stored, put in a bundle,
frame or armor stand, crafted with, or placed, eaten or thrown, because the next join, respawn or world
change hands out a fresh copy and the old one would be a free extra.

**Two items in one slot: one wins.** A player who qualifies for both gets the one with the higher
`priority`, or on a tie the one listed later. A world file's items count as listed after `config.yml`'s,
so with `inherit-default: true` the world's item takes the slot. The other item is not given, and every
other slot is still filled as usual. A warning at load names the pair. This is how a VIP item replaces
the normal one: put both in the same slot and give the VIP one the permission and `priority: 1`.

**A mistake in the config at startup skips only what it breaks.** A broken item is left out, a world
whose file can't be read gets no items (worlds the file only listed under `worlds:` fall back to
`config.yml`, because the list couldn't be read either), and a bad setting uses its default, each with a line in the
log. If `config.yml` itself can't be read, no items are active until it is fixed and reloaded. `/royaljoin reload` is stricter: if anything is wrong it changes nothing and keeps the
configuration that was running.

**A full inventory delays the item.** If ordinary items fill the inventory and one sits in the
item's slot, there is nowhere to move it, so the refresh is skipped, and the player and the log are told
once. The item follows within seconds of there being room, or at the next join, respawn or world change
if `settings.permission-check-seconds` is 0.

**A new rank's item appears within seconds.** Every `settings.permission-check-seconds` (default 5, 0 for
off) RoyalJoin compares the items a player should have with those it last gave, and refreshes on a
difference. It doesn't look at the inventory, so an arena plugin that empties it is left alone. The one exception is a player still waiting for room:
they get their item as soon as there is some.

**Placeholders are updated when the item is applied**, or every `refresh-seconds` where an item sets it.
PlaceholderAPI runs on the main thread, so avoid very short intervals with slow placeholders.

**Pick-block (middle click) never moves a locked item.** If the picked block would land in its slot,
it goes to another hotbar slot instead.

**Animals, piglins, blocks and bows can't take the item.** Right-clicking an animal, a piglin, an
item frame or an allay with it does nothing, and a bow won't fire it. Players, villagers, NPCs, boats
and minecarts still respond as usual, and so do mounts unless the item is something they eat or wear. A material nothing reacts to (the default nether star, a
compass, a clock) is still the safest choice.

**A command that nothing handles is logged.** The first time an item's command goes unhandled after
a start or reload, the log names the item and the command, which catches a `/menu` that no plugin
provides.

**Treat `as-console` commands as privileged input.** Prefer fixed commands and RoyalJoin's `%player%`
placeholder, which is replaced with the clicking player's account name. Do not put PlaceholderAPI
values that players can control (for example nicknames, display names or chat input) into a console
command. Test the final command with an unprivileged account, and use `as-console: false` unless the
target command genuinely requires console permissions.

**Items are identified by a tag, not by material or name.** Renaming one, or configuring two items
that share a material, doesn't confuse it.

**An item the plugin can no longer resolve stays locked.** If you delete an item from config, existing
copies can't be stashed in a chest or sold — `/royaljoin reload` removes them properly.

**On disable, items are taken back**, so they don't persist as ordinary items to be duplicated at next
startup.

### Interaction with per-profile inventories

If another plugin swaps a player's whole inventory — a per-profile skyblock system, for example — it
may capture this plugin's item into its saved inventory and hand it back on a different profile,
producing duplicates or losing it. Where that plugin can exclude a slot from its snapshot, exclude the
one used here.

For RoyalSkyblock, keep its default:

```yaml
profile:
  externally-managed-hotbar-slots: []
```

RoyalJoin marks its items as belonging to the player, so RoyalSkyblock versions that know the mark
(`royalskyblock:keep_across_profiles`) never save them into a profile. With older versions RoyalJoin
removes its old copies by tag on the next refresh. Either way no slot needs excluding.
Excluding slot 9 is not recommended: RoyalSkyblock goes by slot number, so whatever ordinary item sits
in that slot (after a player moves an unlocked menu item, or in a world where the item doesn't apply)
is left out of the profile save and carried to the next profile, an Ironman one included.

---

## Metrics

Reports anonymous usage to [bStats](https://bstats.org/plugin/bukkit/RoyalJoin/33888). Turn it off for
the whole server in `plugins/bStats/config.yml`.

---

## Building

```bash
mvn clean package     # target/RoyalJoin.jar
```

Building requires JDK 25 or newer because the configured `paper-api 26.2.build.123-stable` dependency
uses Java 25 class files. RoyalJoin's own classes are emitted as Java 21 bytecode via
`maven.compiler.release`, and the plugin declares Bukkit/Paper API version `26.2`.

The Java 21 bytecode target is not a verified Java 21 runtime claim: the server and its Paper API must
also support that runtime.

The final reliability check passed **43 required live-harness assertions** on Paper 26.2 build 129
with Eclipse Temurin Java 25.0.4.1+1, in addition to the prior 21 automated tests. Login and reconnect,
container clicks, and use-item checks used real client protocol actions; death and respawn were real
server lifecycle events. Fixture and configuration changes, permissions, snapshots, teleport,
reflection, and PlaceholderAPI fault injection were server-side harness actions. Drag, number-key,
creative, drop, offhand, item-frame, allay, and armor-stand protection checks used synthetic Bukkit
events rather than client gestures. See the [actual-player harness documentation](qa/player-harness/README.md)
for the test setup and coverage.

These results are evidence for that exact Paper and Java environment, not a broad compatibility
guarantee. Other Minecraft versions, Paper builds, server implementations, Java versions, unrelated
integrations, and load or performance behavior were not verified. Test upgrades on a staging server
with backups.
