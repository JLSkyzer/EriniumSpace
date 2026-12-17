# Server configuration

`<world>/serverconfig/eriniumspace-server.toml`, one per world, written on first start and sent to the clients that
join. Modpacks ship defaults by putting the file in `defaultconfigs/`.

The engine **sleeps** while no other mod registers anything and no data pack or mod has a file under
`data/<namespace>/eriniumspace/`: it creates no folder in the world and `/space` is not available. The settings below
only matter once it is awake.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | `false`: the space features stay idle. Saved data is left untouched |
| `storage.backend` | `eriniumspace:files` | Where space data is kept. A mod may register another one; if the one named here is not registered, or cannot be opened, the server does not start |
| `storage.flushSeconds` | `30` | Real seconds between two grouped writes. Everything is also written when the world saves and when the server stops |
| `storage.backupIntervalMinutes` | `30` | Real minutes between automatic backups, `0` to disable them. Only the built-in `files` backend is backed up by the engine |
| `storage.backupsKept` | `6` | Backups kept |
| `events.history` | `200` | Ended space events kept |
| `events.catchUp` | `20` | After a long stop, occurrences recreated per event type, the current one included |
| `travel.defaultSpeed` | `8000` | Metres per universe second of a voyage, when nothing else decides |
| `travel.minimumSeconds` | `30` | Duration of the shortest voyage, in universe seconds |
| `vessels.reseatSeconds` | `15` | Seconds a player who was seated has to be seated again after rejoining, before leaving the crew (a cancelable `VesselLeaveEvent`); `0` keeps them aboard for ever |
| `limits.vesselsPerOwner` | `0` | Vehicles one owner may have, `0` for no limit |
| `limits.regionsPerOwner` | `0` | Regions one owner may have, `0` for no limit. Prototype stations are regions and count too |
| `permissions.operator_level` | `2` | Minecraft permission level that counts as operator: acting on what others own, administration commands (backup and station restore need at least 3) |
| `permissions.default_owner` | `eriniumspace:player` | Ownership provider of what a player creates; a player it gives nothing keeps it |
| `objects.sectorSize` | `1024` | Edge in metres of the sectors free objects are sorted in for searches; changes search speed only |
| `clients.syncIntervalTicks` | `20` | Ticks between two updates of what each player's client knows. Players are spread over the interval, so they are not all updated on the same tick |
| `clients.requestsPerSecond` | `20` | Request packets read per player and second, departure orders included. Past it a few are answered `busy`, the rest are dropped unread |
| `clients.destinationListsPerSecond` | `4` | Destination lists computed per player and second: each one costs an estimate per destination |
| `clock.maxRate` | `100000` | Highest number of universe seconds per real second that can be asked for |
| `clock.policy` | `eriniumspace:elapsed` | What happens to universe time while the server is stopped: `eriniumspace:elapsed` (as if it had kept running), `eriniumspace:paused` (resumes where it was), or a policy a mod registers |
| `protection.enabled` | `true` | Keep closed parcel spaces to operators outside regions |

## Regions and parcel spaces

A data pack or a mod declares a parcel space in `data/<namespace>/eriniumspace/spaces/<name>.json`:
`{"format":1,"dimension":"mymod:void","cell_spacing":4096,"cell_size":512,"floor_y":96}`. Outside its regions such a
dimension is closed to players who are not operators (`"closed": false` opens it). The dimension must not be a
`minecraft:` one: freed cells are emptied before they are used again. The grid is frozen in the world the first time
a region is made in that space.

A region's rules come from its `RegionType`. The innermost region decides and operators always pass. Pistons, flowing
liquids, spreading fire, what a liquid turns into, dispensers, droppers and falling blocks are judged like any other
mechanism: by default they act inside the region they start from and not into another one. An explosion spares the
entities of a region as it spares its blocks; players and monsters are never spared. Forge has no event for liquid flow,
fire spread, dispensing nor a falling block landing, so targeted mixins cover them. A modded fluid, fire or dispenser
that replaces the vanilla code is not covered, nor are lightning or mods that write into the world directly.

A region made of parcels stays inside them (`setBoxes` cannot take it elsewhere) and keeps all of them until it is
removed. No box is placed on a parcel that is still waiting to be emptied. Moving a player with the engine (a transit,
an atmosphere crossing) is never undone by a confining region.

## Permissions with Erinium Rank Renewed

Erinium Rank Renewed is optional. When it is there, these keys are declared:

| Key | Type | Effect |
|---|---|---|
| `eriniumspace.admin` | boolean | Counts as operator |
| `eriniumspace.vessel.max` | integer | Vehicles this player may own; `-1` (default) keeps `limits.vesselsPerOwner`, `0` forbids |
| `eriniumspace.region.max` | integer | Regions this player may own; `-1` (default) keeps `limits.regionsPerOwner`, `0` forbids |
| `eriniumspace.command.<name>` | boolean | Use one administration command: `event`, `time`, `stats`, `check`, `backup` |
