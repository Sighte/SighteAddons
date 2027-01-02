# Sighte Addons

A client-side Fabric mod for Hypixel SkyBlock Catacombs that gives **every player in the run one
number: their Clear Score.** No HUD, nothing to place, nothing drawn while you play.

Minecraft **26.3** · Fabric · client only

## Install

Fabric Loader `>=0.20.1`, Fabric API, fabric-language-kotlin `>=1.14.2`, Java 25 or newer. Drop the
jar into `mods/`.

## What you see

When a run ends, everybody's score appears in chat, with their rooms, secrets and deaths. Hover a player
for the rooms behind the score, click the headline for the map. The Mage is shown apart from the
clearers: how long blood took, and the grade for it.

What that looks like is up to you. `/sa settings` has a small picture of each design, and one click
picks it:

- **Map**, the default: the dungeon with its doors, in the colours of who cleared it. Point at a room for who got what.
- **Table**: the scores as a ladder of colours, with a bar for each.
- **Tiles**: a tile per player with a big score.
- **Team bar**: the party as one bar, shared out by score. Only four lines.
- **Best first**: the best clearer up front, everybody else below.
- **Text**: plain text. A chat too narrow for one of the others gets this too.

The headline also says how hard the map was, like `Map: Super Hard 17.7` (see [below](#the-map-score)). A chat too
narrow for it leaves it out.

**Tell the party**, off by default, sends the run to party chat in one message:

`M7 clear 2:23 [Map: Super Hard 17.1] #1 Sighte 7.9 #2 Mirabelle 4.5 #3 Kestrel 3.0 [Blood: Zephyr_Q 46.2s S]`

Party chat knows no colours. Whoever has this mod sees it in colours and with a line for each part, everybody else
as above.

It is sent once per run, also if several of you have it on, and not if you were alone, left early or joined late.

`Show the last run in chat` in the settings prints the last run again in the design you picked.

`/sa` opens the **map of the run**: the dungeon as it was, with everybody's route in the colour of their
class.

- Pick a player, and the map shows what they got in each room and how long they were in it.
- Every door is where it was. Wither doors have black posts, the blood door red ones, and in the replay they
  stay shut until they were opened. `?` is a room nobody ever opened. Runs from before 2.0.0-dev6 only have
  the doors somebody walked through.
- Point at a room to see who was there, before and after the clear, and what it paid them.
- Every room shows its secret counter as it stood at that moment, like `3/7`, and it counts up as the run
  plays. Hypixel shows that counter only to those in the room, so it is what you saw, plus a full count
  at the green checkmark. With NoammAddons installed the mod also reads the counters off its map, which
  NoammAddons shares between its users in a party. `?/7` is a room nobody's counter was seen for.
- Drag the timeline or press play to watch the run again. Red is the blood camp, crosses are deaths, and the yellow line is 300 score.
- The button next to the time sets how fast: 1× is the original speed, up to 20×. It is remembered.
- Arrow keys: up and down for the players, left and right for the runs. Space plays, 1 to 5 set its speed, Tab changes the page.

The last 50 runs stay on your machine, in `config/sighteaddons/runs/`, and are listed under History. Solo clears
have a [list of their own](#solo-clears).

| Command | |
|---|---|
| `/sa` | the map and the scores of the last run |
| `/sa settings` | the settings |
| `/sa score` | the standings right now, in chat |

## The Clear Score

**Clearers** get

- each cleared room's worth, split by how long each player was in it *before* it was cleared. Less than
  a second, or less than 15 % of the longest stay, is walking through;
- a puzzle's worth, for whoever solved it. Blaze, Quiz, Creeper Beams and Tic Tac Toe are only marked as
  done a while after the last move, so leaving early costs nothing and walking in afterwards earns
  nothing. Chat names the solver of Quiz, Tic Tac Toe and Three Weirdos; for the others it is whoever
  stayed longest, with those who were there at the same time;
- 0.25 per secret, as another mod counted them or else estimated;
- 0.25 for each of the run's first five crypts, by who stood there when it broke;
- 0.5 for the Mimic and 0.25 for the Prince, once per run each. Those are worth two and one score on Hypixel, and a
  crypt is worth one. The Prince goes to whoever Hypixel tells about it, and the Mimic is shared by whoever stood
  in its room. If your client did not see it, it is whoever says "Mimic killed" in party chat, as Odin and
  NoammAddons do for you.

The Mage on the way to blood is left out of all that, so nobody loses points by clearing next to them.

A room is worth how long it takes: `0.75 · √(its time / the median time)`, from the average clears of 2,105
runs (`roomtimes.json`, September 2026). Four times the time is twice the worth. The times come with the mod,
so everybody has the same ones. Some examples:

| Room | Average clear | Worth |
|---|---|---|
| Zodd | 1.7 s | 0.45 |
| minibosses, Old Trap | 3.0 to 3.7 s | 0.60 to 0.66 |
| Skull | 8.1 s | 0.97 |
| New Trap | 9.3 s | 1.05 |
| Slime | 17.9 s | 1.45 |
| Ice Fill | 36.1 s | 2.06 |

Without a time, an ordinary room is worth `0.75 · √segments`, a puzzle or trap 1.0 and a miniboss 0.63. Rare
rooms were seen a few times at most and stay close to 1.0. Blood, entrance and fairy are worth nothing.

**The Mage** gets the blood camp and nothing else, from the door opening to "You may pass.", in
Hypixel's own ticks:

| Camp | Grade | Points |
|---|---|---|
| 45 s or faster | S+ | 12 |
| 47 s | S | 10.2 |
| 49 s | A | 8.4 |
| 51 s | B | 6.6 |
| 53 s | C | 4.8 |
| 55 s | D | 3 |
| up to 60 s | F | falling to 0 |
| slower | Kick | 0 |

The Mage is not ranked against the clearers. Past 60 seconds the chat offers `/p kick`: clicking
it only types the command, sending it is up to you.

If somebody else camps, they get those points on top of their rooms and the Mage is scored as a clearer.

**Secrets per player** are never sent by Hypixel. ADM, NoammAddons (clear info of its dungeon map), Odin
(Secrets Counter), Stella, Devonian, Frost, BetterMap and Skyblocker look them up and print them into your
chat after a run. This mod takes those numbers as they are and holds its summary back for them, 12 seconds
at most. A mod that is not in this list works too, if its line names the player and the secrets. If exactly
one player is left out, as Odin does with you, they get the rest of the party's total, marked `~`.

A real count always wins. Only players without one, or everybody if no such mod is there, get an estimate,
marked `~` as well: each room's secrets go to those who were in it, mostly to whoever stayed longest and
mainly for the time after it was cleared. In three runs that ADM counted, it was off by 0.4 to 1.1 secrets
per player. The same goes for a zero that cannot be: Hypixel's answers sometimes come too early, and then the
counts do not fit the party's total. While another player has no count, a zero stands unless the estimate has
six or more for that player: what is missing is most likely the other's.

Right after a run that was given up, the counts may have its secrets in them and come to more than the party
found. Those furthest above the estimate are then replaced by it, so that the party's total is right again.

## The clear time

The clear is done at **300 score**, because from then on you may enter the boss. Waiting at the portal does not
count. Hypixel does not say when that is, so this mod takes it from the ones that do:

| Mod | |
|---|---|
| Odin | `300 Score Alert`, on by default |
| NoammAddons | its line `300 score reached in 5m 12s` |
| Devonian | `ScoreTime` |
| Skyblocker, Stella | the title or the party message for 300 score. They name no time, so the moment counts |

If only a teammate has such a mod, its message in party chat is enough. Without any, there is no clear time and
you see how long the whole run took. The time changes nobody's Clear Score: rooms after 300 still count.

## Solo clears

A run counts as solo if you were the only player in it from the start and reached 300 score. It does not matter
whether you go on to the boss or leave.

They are listed under **Solo** in `/sa`, by floor and fastest first, and not in the History. A click opens the run.
After the run, chat says how the time compares with your best on that floor. The last 200 stay in
`config/sighteaddons/solo/`, and the fastest of each floor always does. Runs from before 2.2.0 have no clear time
and stay in the History.

A Mage who is alone is scored like every other clearer.

## The map score

`Map: Super Hard 17.7` is what all rooms of the map are worth together, cleared or not. More points are more to
clear. Whether that is easy or hard depends on the size of the map: a usual one with 36 cells comes to
about 16, one with 30 to about 14.

| Next to a usual map | |
|---|---|
| 87 % or less | Super Easy |
| up to 95 % | Easy |
| up to 105 % | Normal |
| up to 109 % | Hard |
| more | Super Hard |

The two at the ends are rare, about one map in ten together.

- In 15 full M7 runs the map score went along with how long the clear took, but loosely: the party matters as much.
- Secrets are not in it. Every map had 50 to 62, and more of them did not make a clear longer.
- The way to blood and between the rooms is not in it either.
- It is shown after the run only, as it would give away rooms nobody has opened. A run left before 300 score has none.

## What leaves your machine

Nothing, unless you switch on **Tell the party**: that message goes to your party chat on Hypixel. This mod asks no API
and uploads no run, route, score or log. On the first launch BlackSkija
downloads its native renderer.

**The debug file** is off by default. Switched on, each run is written to
`config/sighteaddons/debug/run-<date>-<floor>.jsonl`, with players as `P1` to `P5`. It also keeps
the lines about the party or about secrets that other mods print after a run, and what they print about 300
score during it, with names replaced. Sharing it is up to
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
- [Barlow](https://github.com/jpt/barlow) (OFL-1.1) is the typeface. See `LICENSE-Barlow`.

MIT, except where the above says otherwise. See `LICENSE`.
