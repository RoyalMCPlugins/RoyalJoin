## 2026.52.1 - 2026-12-25

### Before you update
- New settings are now added to your `config.yml` at startup, with their comments. Your own lines are not changed, and the old file is kept as `config.yml.bak-<date>`.
- Nothing is ever added under `items`. Items you removed stay away.
- There are no other changes for players in this version.

## 2026.52.0 - 2026-12-24

### Before you update
- An old `config.yml` keeps working as it is. New options are off until you set them, apart from the check below.
- If you set `externally-managed-hotbar-slots: [9]` in RoyalSkyblock for this plugin, set it back to `[]` once RoyalSkyblock is on 2026.52.1.
- When two items share a slot, a player now gets one of them: the higher `priority`, or the one listed later.
- `settings.permission-check-seconds` (5 by default) gives or takes an item within seconds when a player's permissions change. 0 turns that off.

### Features
- Several actions per item, or a different one per click.
- Player heads, custom heads and item models.
- Per item: a cooldown, live placeholders, a priority when two items share a slot, and letting chests and doors open.
- World names with `*`, and one world file for several worlds.
- `/royaljoin refresh` for staff, and `/royaljoin toggle` for players (off by default).
- Items are handed out again on a RoyalSkyblock profile switch.

### Fixes
- Join items stay with the player and in their slot.
- When the config can't be read, inventories are left alone.

## 2026.50.0 - 2026-12-10

### Fixes
- keep join items out of blocks that take the held item (#14) (`68f7c29`)
- read the join item id without copying the item meta (#12) (`bbe92e0`)

## 2026.41.1 - 2026-10-11

### Fixes
- keep unlocked join items inside the player inventory (#11) (`304f0c9`)

## 2026.41.0 - 2026-10-10

### Fixes
- show the shipped cooldown message when the key is missing (#10) (`06131c7`)

### Refactors
- read all player-facing text from config (#9) (`201986f`)

### Documentation
- add AGENTS.md with the suite's development standards (#6) (`8481a11`)

## 2026.40.0 — 2026-10-03

### 🐛 Fixes
- inventory safety and atomic configuration reload (#5) (`b72ecd6`)
- use the ISO week-year for release versions (`bea4383`)

## 2026.39.1 — 2026-09-24

### 🐛 Fixes
- only block item frames and allays for pinned items (`5631047`)
- close ways a pinned item could escape or outlive its permission (`7f6a244`)

### 📝 Documentation
- add MIT license (`d16966f`)

## 2026.39.0 — 2026-09-23

### 🔧 Other
- paper-api 26.2.build.121-stable -> 26.2.build.123-stable (`2b3b4e6`)

## 2026.37.0 — 2026-09-13

_Maintenance release._

## 2026.36.1 — 2026-09-06

### 🐛 Fixes
- release at 10:00 Central or later, not exactly 10:00 (`4fb129b`)

## 2026.36.0 — 2026-09-06

### ✨ Features
- report anonymous usage to bStats (`3c0271f`)
- custom-model-data per item (`84691ab`)
- PlaceholderAPI support in names, lore and commands (`9f3636b`)

### 🐛 Fixes
- stop destroying a stackable item displaced from a configured slot (`69dc376`)

### 📝 Documentation
- state the Paper 26.2-or-newer requirement (`efdb3c1`)

## 2026.32.0 — 2026-08-07

### ✨ Features
- per-world item overrides (`4bc3d55`)
- pin items to hotbar slots that run a command (`6341ea1`)

## 2026.29.0 — 2026-07-18

### ✨ Features
- RoyalJoin — pin items to hotbar slots that run a command when clicked
