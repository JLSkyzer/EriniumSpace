# Erinium Space

A Forge 1.20.1 mod that adds a data-driven space universe to Minecraft: celestial bodies on real orbits,
block-built stations, voyages that continue while nobody is watching, landable planets and asteroid fields.

**Status:** under construction. Today: the universe and its sky, stations, a shuttle that carries you between
planets, moons and stations, two landable example worlds, an asteroid belt, wrecks, comets and solar storms.

- Java 17, pure Java. `space-core` has no Minecraft dependency, `space-api` is what other mods compile against,
  `space-mod` is the engine and `space-example` a mod built on the API only.
- Requires [AxionEngine](https://maven.eriniumlab.com/); Erinium Rank Renewed is optional.
- Build: `./gradlew build`
- Design: [docs/superpowers/specs](docs/superpowers/specs) (French)

## Travelling

1. Craft a **launch pad**, place it on the ground and use it: you board your shuttle, in orbit above that world.
   Players standing next to the pad come along.
2. In the cabin, use the **navigation console** to pick a destination. The voyage takes real time and goes on while
   you are offline.
3. Use the **airlock** to step out: onto a landing site, or onto the dock of a station.
4. Craft a **station core** and use it aboard your idle shuttle to found a station in that orbit (rename the core on
   an anvil to choose the station name).

The map also lists the closest asteroids and any signalled wreck. An asteroid or a wreck turns into a real place
the first time someone steps out there; it stays for good once a player mines or builds on it.

A shuttle stays where you left it. Using a launch pad elsewhere calls it, with the travel time it needs.

## Commands

| Command | Who | What it does |
|---|---|---|
| `/space bodies`, `/space body <id>`, `/space time` | everyone | Read the universe |
| `/space goto <body>` | operator | Watch the sky from an orbit around a body |
| `/space time rate <rate>` | operator | Speed up or freeze universe time |
| `/space station list`, `info <name>` | everyone | Stations you can see |
| `/space station create <name>`, `go <name>` | operator | Create a station, teleport to its dock |
| `/space station invite\|kick <name> <player>`, `public <name> <true\|false>`, `rename`, `delete <name> confirm` | owner | Manage a station |
| `/space station restore <name> [backup]` | level 3 | Put missing blocks and lost block states back, from the current mirror or a dated backup |
| `/space event list`, `start <type>` | operator | Watch or trigger events |
| `/space scenario list`, `start <id>`, `stop <id>` | operator | Run a scenario: a sequence of events |
| `/space sector info` | operator | The sector of space you are in, its state and what mods put there |
| `/space stats`, `check`, `backup` | operator | Maintenance |

`restore` never removes or replaces another block, and gives back no item stacks (it would duplicate them).
Fluids or energy stored by other mods inside their block entities are restored as they were mirrored.

## Data

Celestial bodies, asteroid fields and zones are JSON files in `data/<namespace>/eriniumspace/bodies/`, `fields/`
and `zones/` of any data pack or mod. See [docs/MODDING.md](docs/MODDING.md). Other mods can add event types (see docs/MODDING.md).
World data lives in `<world>/eriniumspace/` (`data/` and dated `backups/`).

Licensed under Apache-2.0.
