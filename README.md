# Erinium Space

A Forge 1.20.1 mod that adds a data-driven space universe to Minecraft: celestial bodies on real orbits,
block-built stations, voyages that continue while nobody is watching, landable planets and asteroid fields.

**Status:** under construction. Today: the universe and its sky, and stations. No shuttle or voyages yet.

- Java 17, pure Java. `space-core` has no Minecraft dependency; `space-mod` is the Forge mod.
- Build: `./gradlew build`
- Design: [docs/superpowers/specs](docs/superpowers/specs) (French)

## Commands

| Command | Who | What it does |
|---|---|---|
| `/space bodies`, `/space body <id>`, `/space time` | everyone | Read the universe |
| `/space goto <body>` | operator | Watch the sky from an orbit around a body |
| `/space time rate <rate>` | operator | Speed up or freeze universe time |
| `/space station list`, `info <name>` | everyone | Stations you can see |
| `/space station create <name>`, `go <name>` | operator (until shuttles exist) | Create a station, dock at it |
| `/space station invite\|kick <name> <player>`, `public <name> <true\|false>`, `rename`, `delete <name> confirm` | owner | Manage a station |
| `/space station restore <name> [backup]` | level 3 | Put missing blocks and lost block states back, from the current mirror or a dated backup |
| `/space stats`, `check`, `backup` | operator | Maintenance |

`restore` never removes or replaces another block, and gives back no item stacks (it would duplicate them).
Fluids or energy stored by other mods inside their block entities are restored as they were mirrored.

## Data

Celestial bodies are JSON files in `data/<namespace>/eriniumspace/bodies/` of any data pack or mod.
World data lives in `<world>/eriniumspace/` (`data/` and dated `backups/`).

Licensed under Apache-2.0.
