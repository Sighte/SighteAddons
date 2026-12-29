# Sighte Addons

A client-side Fabric mod for Hypixel SkyBlock Catacombs that gives **every player in the run one
number: their Clear Score.** No HUD, nothing to place, nothing drawn while you play.

Minecraft **26.1.2** · Fabric · client only

## Install

Fabric Loader `>=0.19.3`, Fabric API, fabric-language-kotlin `>=1.13.13`, Java 25 or newer. Drop the
jar into `mods/`.

## What you see

When a run ends, a headline and one line per player appear in chat: score, bar, name, rooms, secrets,
deaths. Hover a line for the rooms behind it.

| Command | |
|---|---|
| `/sa` | the last run in full |
| `/sa settings` | the settings |
| `/sa score` | the standings right now, in chat |

## The Clear Score

**Clearers** get

- each cleared room's worth, split by how long each player was in it *before* it was cleared. Less than
  a second, or less than 15 % of the longest stay, is walking through;
- 0.25 per secret;
- 0.25 for each of the run's first five crypts, by who was in the room.

| Room | Worth |
|---|---|
| ordinary | `0.75 · √segments`: 0.75 for a 1x1, 1.5 for a 1x4 or 2x2 |
| puzzle | 1.0 · Water Board 1.5 · Ice Fill 2.0 |
| special: miniboss, rare, trap | 1.0 flat, like a hard 1x1 |
| blood, entrance, fairy | nothing |

Ordinary rooms and puzzles move from there towards their measured clear time, if version 1.x left its
`config/sighteaddons/roomstats.json` behind: at ten recorded clears both count the same.

**The Mage** gets the blood camp and nothing else, from the door opening to "You may pass.", in
Hypixel's own ticks:

| Camp | Score |
|---|---|
| 44 s or faster | 12 |
| 52 s | 9 |
| 60 s | 6 |
| slower | halved every further 16 s |

If somebody else camps, they get those points on top of their rooms and the Mage is scored as a clearer.

**Secrets per player** are never sent by Hypixel. In this order, the mod uses: the lookup below; what
NoammAddons, Stella, BetterMap, Odin, Skyblocker, Devonian or Frost print into your chat; and otherwise
an estimate from who was in which room, marked `~`, which adds up to the party's real total.

## What leaves your machine

No run, no score and no log is ever uploaded. There is one request, and a switch for it:

- **Secret lookup** (on by default) asks this project's API proxy for the lifetime secret total of each
  party member, before and after the run. It sends their UUIDs and nothing else. If the proxy does not
  answer, the estimate is used.

On the first launch BlackSkija downloads its native renderer.

**The debug file** is off by default. Switched on, each run is written to
`config/sighteaddons/debug/run-<date>-<floor>.jsonl`, with players as `P1` to `P5`. Sharing it is up to
you.

## Performance

Nothing runs per frame unless the `/sa` screen is open. In a dungeon, positions and checkmarks are read
five times a second and the tab list once; elsewhere the sidebar is looked at once a second.

## Build

```bash
./gradlew build     # jar + copy to dist/
./gradlew test
```

Class names are Mojmap; there is no `mappings` line in `build.gradle` on purpose.

## Known limits

- A room's name comes from its blocks, so a room whose chunks were never loaded here has none. It is
  then scored by its size and its colour on the map.
- The room database depends on the version: if Hypixel rebuilds a room, it needs that room's new hash.
- The formats of other mods come from their sources. A mod that rewords its line is no longer read.

## Credits

- [Odin](https://github.com/odtheking/Odin) (BSD-3-Clause, © 2025 odtheking): `RoomDatabase.kt` and
  `rooms.json` are derived from it, as are the boss-room bounds, the tab-list regex, the ends of the
  blood camp and counting ticks off `ClientboundPingPacket`. See `LICENSE-Odin`.
- [Skyblocker](https://github.com/SkyblockerMod/Skyblocker) (LGPL-3.0): reference for the grid maths, map
  colours and checkmark scan. No code copied.
- [BlackSkija](https://github.com/DreamcastERA1/BlackSkija) renders the screen. See `LICENSE-Skija`.
- [Inter](https://github.com/rsms/inter) (OFL-1.1) is the typeface. See `LICENSE-Inter`.

MIT, except where the above says otherwise. See `LICENSE`.
