# Server configuration

`<world>/serverconfig/eriniumspace-server.toml`, one per world, written on first start and sent to the clients that
join. Modpacks ship defaults by putting the file in `defaultconfigs/`.

The engine **sleeps** while no other mod registers anything and no data pack or mod has a file under
`data/<namespace>/eriniumspace/`: it creates no folder in the world and `/space` is not available. The settings below
only matter once it is awake.

## What mods set on top

A mod can set any setting without touching this file: once at registration (`RegisterSpaceEvent.setting`) or while the
server runs (`SpaceService.settings()`). What a mod sets **wins over the file**; nothing is written to the file or
saved, and what was set while running is forgotten when the server stops.

Some settings can also differ **from one world or one body to another**, set by the same calls with a world, or carried
by a body as the `eriniumspace:settings` component (data pack or code). The most precise wins: the world, then the body
(the one of the surface, or the one that dominates the point in space), then the server.

| Can differ by world or body |
|---|
| `environment.apply.*`, `environment.gravity.altitudeFalloff`, `fallDamage`, `maxSpeed` |
| `environment.breath.minOxygenKpa`, `gases`, `environment.vacuum.belowKpa`, `environment.deepSpaceKelvin` |
| `environment.thermal.*`, `environment.radiation.starDoseAtOneMetre`, `maxDose`, `resetOnRespawn`, `environment.volume.leakPerSecond`, `environment.laws.*` |
| `environment.axion.push`, `densityPerKpa`, `atmosphereDrag`, `radialGravity`, `weather.axionEngine` |
| `weather.solar.law`, `activity`, `period`, `radiationGain`, `temperatureKelvins` (a star's own body carries its values; a line of `weather.solar.stars` still wins) |
| `meteors.*`, except `maxActive` |

Every other setting is the same for the whole server.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | `false`: the space features stay idle. Saved data is left untouched |
| `keepAwake` | `false` | The engine works even though no mod registers anything and no data pack has a file of its own (`RegisterSpaceEvent.keepAwake` does the same) |
| `storage.backend` | `eriniumspace:files` | Where space data is kept. A mod may register another one; if the one named here is not registered, or cannot be opened, the server does not start |
| `storage.flushSeconds` | `30` | Real seconds between two grouped writes. Everything is also written when the world saves and when the server stops |
| `storage.backupIntervalMinutes` | `30` | Real minutes between automatic backups, `0` to disable them. Only the built-in `files` backend is backed up by the engine |
| `storage.backupsKept` | `6` | Backups kept |
| `events.history` | `200` | Ended space events kept |
| `events.catchUp` | `20` | After a long stop, occurrences recreated per event type, the current one included. A data pack may set another number for one type (`catch_up`) |
| `events.maxActive` | `16` | Space events running at once, `0` for no limit. Past it, a request is refused (`LIMIT_REACHED`), an occurrence is dropped, a chained event or a scenario step waits. A namespace a mod gave its own quota (`eventQuota`) is counted apart |
| `events.maxChainDepth` | `8` | How many events one chain may bring after the first |
| `events.maxPending` | `256` | Chained events waiting for their time; past it, further ones are dropped and logged |
| `events.tickSeconds` | `1` | Real seconds between two checks of the running events: their while conditions and their `onTick` |
| `events.checkTicks` | `20` | Server ticks between two checks of the space events: starting what is due, ending what is over, following chains, advancing scenarios. `events.tickSeconds` cannot go faster than this |
| `events.restartGraceSeconds` | `30` | Real seconds after a start during which the while conditions of the events that began before it are not judged, so that players have time to come back |
| `events.scenarioRetrySeconds` | `30` | Real seconds (20 server ticks each) a scenario waits before trying again a step that was refused (a condition of its event type false, `events.maxActive` reached, or its start cancelled by a mod); `0` tries at every check. The step's own condition is still read at every check. Not kept across a restart |
| `travel.defaultSpeed` | `8000` | Metres per universe second of a voyage, when nothing else decides |
| `travel.minimumSeconds` | `30` | Duration of the shortest voyage, in universe seconds; `0` to allow instant ones. A `TrajectoryPlanner` can set its own (`minimumDuration`), and `VesselDepartEvent.setDuration` is not bound by it |
| `transit.playerMinimumTicks` | `44` | Server ticks a change of world with a player waits at least, so that the client veil covers the screen; a passage can ask for more or less (`TransitRequest.minimumTicks`) |
| `transit.timeoutSeconds` | `30` | Real seconds a change of world waits for the chunks it arrives in before it is cancelled |
| `vessels.reseatSeconds` | `15` | Seconds a player who was seated has to be seated again after rejoining, before leaving the crew (a cancelable `VesselLeaveEvent`); `0` keeps them aboard for ever |
| `vessels.dockReach` | `64` | Blocks between the origins of two vessels' bodies (not between their sockets) beyond which `VesselService.dock` answers `UNREACHABLE`, before any mod is asked (AxionEngine itself has no distance check, and two craft in different cells of the flight zone are millions of blocks apart); `0` for no limit. It applies to `dock` only: an attach made by a player's gesture, by another mod straight through AxionEngine, or judged by `AxionLinks`, is not measured |
| `vessels.dockedMoveTogether` | `true` | A vehicle that lands, flies, takes off or changes world takes what is docked to it, and its loose loads. `false`: it goes alone, the links undone. A mod decides vehicle by vehicle with `VesselTowEvent` |
| `vessels.linkWatchTicks` | `10` | Server ticks between two readings of the docked vessels (the reading runs with the vessel-body tick, every `vessels.watchTicks`, so a smaller value reads as often as that tick); what appears between two readings without a dock call or a gesture is told to the mods as `VesselLinkEvent.Restored` (a dock found again after a reload or a restart); a body that cannot read its links at a reading is skipped, not taken for undocked |
| `vessels.passageTimeoutSeconds` | `30` | Real seconds a craft with nobody aboard waits for the chunks it changes world to |
| `vessels.passageRetryTicks` | `100` | Ticks before a passage that failed is tried again |
| `vessels.tripCheckTicks` | `5` | Ticks between two looks for voyages that are over |
| `vessels.watchTicks` | `10` | Ticks between two looks at the craft: take-offs and landings, ways in and out of atmospheres, passages, objects, regions |
| `vessels.bodySearchTicks` | `100` | Ticks a lasting body is looked for, where it was last seen and with that place loaded, before its vehicle is said to miss it (`VesselBodyMissingEvent`). A repaired vehicle that waits for the craft of its wreck gets a new one after the same time, also when the world of that craft, or the mod that made it, is no longer there. `0`: looked for without end, nothing is said nor replaced |
| `limits.vesselsPerOwner` | `0` | Vehicles one owner may have, `0` for no limit |
| `limits.regionsPerOwner` | `0` | Regions one owner may have, `0` for no limit. Prototype stations are regions and count too |
| `limits.regionCellsPerSide` | `64` | Most parcels one region takes along x, and along z, from 1 to 4096 |
| `permissions.operator_level` | `2` | Minecraft permission level that counts as operator: acting on what others own, administration commands (backup and station restore need at least 3) |
| `permissions.operator_bypass` | `true` | Operators pass the rules of regions and vessels without their owner's rights. `false`: they need the rights like anyone (administration commands stay theirs). A type refuses them on its own with `operatorsBypass` |
| `permissions.default_owner` | `eriniumspace:player` | Ownership provider of what a player creates; a player it gives nothing keeps it |
| `permissions.disabled_commands` | `[]` | Commands of the engine nobody sees: subcommand names (`"meteor"`, `"zone"`…) or `"*"` for `/space` altogether, for a mod or a pack that brings its own |
| `spatial.index` | `eriniumspace:frames` | How space is sorted for searches: `eriniumspace:frames`, `eriniumspace:linear` (looks at everything: right for a few things, or to check another), or one a mod declares with `RegisterSpaceEvent.spatialIndex`. An unknown name is logged and gives `eriniumspace:linear`. Read when the server starts; it changes the speed of searches, never what they find |
| `spatial.refreshTicks` | `20` | Ticks for which the place of a moving thing stays sorted. More: less work each tick, but searches look at more things. `0`: every moving thing is sorted again at the first search of each tick. It never changes what a search finds. Nothing is sorted until a mod searches, or until there are more than a few dozen zones in space |
| `objects.sectorSize` | `1024` | Edge in metres of the sectors, the cubes space is cut into around every body and system. A world keeps the size it had when its first sector was filled; the log says so if the setting differs. If every sector record is ever lost with a damaged file, nothing else tells that size and this setting is used: keep it equal to the size the log says. Searches do not use it (see `spatial.index`) |
| `sectors.activeRadius` | `8192.0` | How far around each player, and each craft with a player aboard, sectors are active, in metres, from the middle of a sector to the middle of another. `0`: players wake nothing up, only the holds of mods do |
| `sectors.idleSeconds` | `30` | Seconds a sector stays active after everyone has left. `0`: none |
| `sectors.nanosPerTick` | `2000000` | Nanoseconds of each server tick for the work of space that no world holds: filling sectors, taking them back, and looking for what meets what. What does not fit waits for the next tick, and at least one work is done per tick. `0`: no limit of time; a tick still ends, since filling asks about 65 536 sectors a tick at most, and taking back looks at about as many things: the rest goes on at the next tick. Two things go over it, because they cannot wait: `SpaceService.setTime` first looks at all that was waiting, and an object or a region whose lifetime ends is looked at to its end before it goes. A starting value, not measured |
| `sectors.climbAfterTicks` | `20` | Ticks after which a waiting work goes up one rank (players, interactions, events, physics, background), so that nothing waits for ever. Behind an endless work for players, the meetings of things (physics) thus wait up to three times this: none is lost, and each is told with the moment it really took place. `0`: it never does |
| `sectors.fillPerTick` | `2` | Sectors filled per tick, at most. `0`: no limit but `sectors.nanosPerTick`, and 65 536 sectors asked about |
| `sectors.reclaimUntouchedHours` | `0.0` | Hours of the universe without anyone near, after which what a mod put in a sector is taken back, if nobody changed any of it, if nothing holds on to it, and if the mod agrees. It is made again the next time someone comes. `0`: never. Nothing at all is taken back while the save has records this engine cannot read (written by a newer one, or damaged): they may hold on to anything. A damaged file the engine had to set aside (`*.corrupt-*`, in `eriniumspace/data` of the world) counts too, even after a restart (the log says it once, when it is found, and `/space check` names every one still there): once you have dealt with it, delete it or move it out of `eriniumspace/data` (a folder inside it is still searched), and sectors are taken back again. The log and `/space sector info` tell how many records there are and in which table; damaged files are only counted, whatever table they were of. A sector whose own record was lost that way keeps what is left in it: whoever put it there does not fill the sector again, and it is never taken back. If every sector record was lost that way while `objects.sectorSize` was no longer the size of this world, the sectors came back at the wrong size: before anything else is filled, stop the server, put the right size back, move the folder `t_sectors` out of `eriniumspace/data`, and start again |
| `sectors.reclaimCheckSeconds` | `60` | Seconds between two searches of the sectors to take back, when `sectors.reclaimUntouchedHours` is on. One that something or a mod keeps is looked at again at the next search. `0`: at every tick |
| `regions.eraseNanosPerTick` | `2000000` | Nanoseconds of each server tick to empty the parcels of removed regions, one parcel at a time, the smallest first. What does not fit waits for the next tick, and at least one chunk is looked at per tick. `0`: no limit of time: a whole parcel is looked at in one tick. One of several cells covers what lies between them too: with cells of 512 blocks every 4,096 (as in the example), 1,024 chunks for one cell, 83,000 for 2 x 2, 157,000 for 3 x 2, 5.5 million for 10 x 10 and 261 million for 64 x 64, at 34 to 140 microseconds each (measured on one machine over 35 parcels of one cell, the least where almost nothing had been written). Such a tick thus lasts about 3 seconds at best for 2 x 2, 3 minutes for 10 x 10; a dedicated server stops itself after `max-tick-time` (60 s by default) and would start the same parcel again. Only for a server whose regions have one cell |
| `regions.eraseChunksPerTick` | `2` | Chunks emptied per tick, at most. `0`: no limit but `regions.eraseNanosPerTick` |
| `regions.eraseChunksHeld` | `32` | Chunks held loaded at once while Minecraft reads their entities, at most. `0`: no limit: every chunk of the parcel somebody has been in may be loaded at once |
| `regions.eraseWaitSeconds` | `120` | Seconds (of 20 server ticks, not of the universe) a parcel may wait for chunks that do not come, or that fill again each time they are emptied, nothing else moving in it, before it is set aside: most often, a damaged file of the world. Only its own turns count, and neither a smaller parcel passing before it nor a player passing through it starts the count of a chunk again: only the chunk itself does, by coming. The parcels behind it then go on. One set aside is given to nobody; the log says once which, where, which chunk and what can be done, and `/space check` names it as long as it lasts. `0`: wait for ever, and every other parcel waits too. A player in a parcel, or above it, is not counted here: its emptying waits for them, the others go on, and once they leave all of it is gone over again. Players who keep coming and going delay it without a limit: 10 x 10 cells of 512 blocks need 1 h 20 to 5 h 20 without anyone passing (computed from the figures of `regions.eraseNanosPerTick`, not timed). A starting value, not measured |
| `regions.eraseRetrySeconds` | `600` | Seconds (of 20 server ticks) before a parcel set aside is tried again, from its first chunk, when no other one waits; of several, the one tried longest ago goes first. `0`: only when the server starts or when its world is opened again, which always try it. Minecraft reads the entities of a chunk once: if their file was damaged, only these two can succeed. A starting value, not measured |
| `collisions.enabled` | `true` | Tell the mods when two things of space meet. `false`: nothing meets anything; the approaches (proximity) are still told. Nothing is looked at either until a mod says that its things meet or watch for others |
| `collisions.idleTicks` | `20` | Ticks between two looks of a thing nobody can see. Each look covers all the time since the last: nothing is missed, only told later, with its real moment. A thing in an active sector and a craft with a body look at every tick. `0` or `1`: all do |
| `collisions.maxStepSeconds` | `60.0` | Seconds of the universe a look takes at once, at most: during them a thing goes in a straight line. A longer look (time sped up) is cut in pieces. `0`: never cut |
| `collisions.maxPieces` | `64` | Pieces of a look, at most: beyond, they are longer than `maxStepSeconds`, and what they find is told as `coarse`. `0`: no limit, and since a pair is judged in one go, a very long look at one pair then takes the time it takes, beyond `sectors.nanosPerTick` |
| `collisions.maxPairsPerTick` | `4096` | Pairs of things judged per tick, at most, besides the time of `sectors.nanosPerTick`. The others wait for the next tick and lose nothing. `0`: no limit. A starting value, not measured |
| `collisions.maxBounces` | `20` | Times in a row one thing goes back to the moment of a meeting before it catches up with the present, at most: one that bounces more often than that in a single look goes on from where it touched last, but from now. `0`: no limit but the precision of the clock (two things that meet again at the very moment they parted go on from now), so it always ends; but two things that bounce fast on each other then take all the time of `sectors.nanosPerTick`, and make a very long tick if that is `0` too, or if the lifetime of one of them ends |
| `collisions.pathTolerance` | `2.0` | A mod that moves a vessel itself, without saying whether it carried it or put it elsewhere: how far from where the velocities of its two poses lead it may be, as a part of the way they make seen from the body it is near, and still have made that way, so met what is on it. `0`: everything a mod writes is a jump, unless it says otherwise (`Displacement.WAY`) |
| `collisions.axion.minSpeed` | `0.5` | Two craft with a body at the same place of the same world meet by the physics of AxionEngine: speed of approach, in metres per second, under which their touch is not told. `0`: all are told, a craft at rest on another included |
| `collisions.axion.minImpulse` | `0.0` | Impulse of that touch, in newton seconds, under which it is not told. It grows with the mass: no single value tells a heavy craft at rest from a light one that hits. `0`: all are told |
| `collisions.axion.rearmTicks` | `10` | Ticks two craft must spend without touching before they can meet again. `0`: each tick of touch is a new meeting |
| `proximity.exitMargin` | `0.05` | Part of the distance asked for that a thing must go beyond it to have left, so that it does not come and go at the edge. It is 1 cm at least. `0`: that 1 cm |
| `damage.enabled` | `true` | Let mods hurt things through the engine. `false`: every hit is refused (`CANCELLED`), repairs still work. Nothing has any point until a mod declares some, whatever this says |
| `damage.pointsPerMegajoule` | `1.0` | Points taken by a hit given as an energy, for each megajoule. `0`: an energy takes nothing. A hit given in points is not concerned |
| `damage.multiplier` | `1.0` | What the points of every hit are multiplied by, once the rules of the mods have spoken. `0`: nothing is hurt |
| `damage.maxDebris` | `32` | Debris one destroyed thing leaves, at most: the first ones its mod names, and the log says how many were left out. `0`: no limit |
| `damage.maxChain` | `10000` | Hits one hit may set off in turn, at most, side by side or one after the other, when the listeners of mods hit back or spread: the next ones are refused, and the log says so. What they set off once a batch of writes is done counts too. It keeps two mods that answer each other without end from stopping the server: 10 000 hits that each break a component, and are each answered, took 0.6 s. `0`: no limit; two mods that answer each other then stop the server |
| `damage.maxDepth` | `64` | Hits going on one inside the other, at most, past the first one: when a rule, or a listener asked before something is done, hits in turn. A further one is refused, and the log says so. Each uses up the stack of the server thread: some 180 destructions inside one another overflow it (177 held and 193 did not, with the default stack of Java on Windows); `-Xss` gives more. What mods do when they are told `ComponentBrokenEvent` or `SpaceDestroyedEvent` is not inside it, and is not counted: these two wait for the first hit to be over, except the `ComponentBrokenEvent` of that first hit itself, told during it once it is applied, after whatever was still waiting. All the others are told in the middle of it, and what is hit from them counts, such as `SpaceDamageEvent`, `SpaceDestructionEvent`, `ObjectRemoveEvent`, `ObjectRemovedEvent`, `VesselBodyLostEvent` and `VesselType.bodyLost`, `VesselLeaveEvent`. `0`: no limit |
| `damage.axion.link` | `AUTO` | Components a mod ties to parts of the craft (`IntegrityLayout.Builder.axionPart`). `AUTO`: while the craft is in a world and has that part, the health of the part is the one of the component, both ways. `OFF`: nothing is tied, only the points of the engine count, and a meteor gives its energy to the points alone, not to the craft |
| `damage.axion.sampleTicks` | `10` | Ticks between two readings of the health of the parts, spread over the vessels. `0`: they are read only when something asks for the points of the vessel or changes them, when its craft leaves the world, and when the world is saved. Whatever this says, a part whose health the engine has just set is read every tick until it shows. A craft that lost its last vital part is then destroyed only at that moment, and a part does not follow a component that recharges by itself |
| `clients.syncIntervalTicks` | `20` | Ticks between two updates of what each player's client knows. Players are spread over the interval, so they are not all updated on the same tick |
| `clients.requestsPerSecond` | `20` | Request packets read per player and second, departure orders included. Past it a few are answered `busy`, the rest are dropped unread |
| `clients.destinationListsPerSecond` | `4` | Destination lists computed per player and second: each one costs an estimate per destination |
| `clients.maxRequestBytes` | `1048576` | Largest request the server rebuilds from a client's parts. Minecraft takes at most 32 767 bytes from a client in one packet: beyond that the request travels in parts, and this is how much of them the server keeps |
| `clients.clockSyncTicks` | `20` | Ticks between two sendings of the universe time to the clients |
| `clients.maxExtrapolationSeconds` | `3.0` | Real seconds a client keeps orbits and poses moving without news from the server, before they stop instead of drifting. Raise it with `clockSyncTicks` |
| `clients.miniatureTicks` | `100` | Ticks between two rebuildings of the miniatures of the mirrored regions |
| `clients.flightSyncTicks` | `2` | Ticks between two updates of the pose of a flying vessel sent to its crew. Their client interpolates between two |
| `flight.recenterRadius` | `1500` | Blocks a group of craft may drift sideways from the origin of its cell before it is brought back. The universe position does not change |
| `flight.recenterHeight` | `1500` | Blocks the lowest craft of a group may be under or over the height of its cell before the group is brought back to that height, without moving it sideways, so that a diving craft never reaches the void of the dimension. Where the floor of the flight dimension is closer than that under the cells, the distance to the floor is used instead and the log says so |
| `flight.joinDistance` | `1000` | Metres of space under which two craft fly in the same cell, as far apart in blocks as in metres. Must be under `flight.splitDistance` |
| `flight.splitDistance` | `1500` | Metres over which two craft of a cell leave it for cells of their own. Must be under the `near` of the zone |
| `flight.maxStep` | `64` | Longest path of one tick counted as flight, in blocks, for a craft whose speed does not say more: a longer jump is a teleport and moves nothing in space. A fast craft is allowed 1.5 times the path its speed makes in a tick (and 2 blocks more), so the speed cap of the physics engine never turns it into a teleport |
| `flight.holdUnmanned` | `true` | Hold still, in its flight zone, a craft that no player is aboard or near. Its velocity is kept and given back. A vessel type may answer otherwise (`VesselType.holdWhenUnattended`) |
| `flight.nearbyRadius` | `256` | Blocks around a craft within which a player keeps it flying |
| `flight.preloadSeconds` | `2` | Seconds of its way ahead of a flying craft whose chunks are asked for in advance, from 0 to 3600. A craft that enters chunks not ready yet stops until they are, then takes its velocity back. A tenth of a second more always comes on top, even with `0`: AxionEngine wants these chunks ready before it lets a craft go on. A craft brought back to the middle of its cell waits, 100 ticks and one more `flight.recenterRadius` of way at most, for the same chunks ahead of its arrival; brought back up or down only, it never waits |
| `flight.preloadBlocks` | `512` | Blocks of that way asked for at most, from 0 to 1000000, whatever `flight.preloadSeconds` says; the tenth of a second is not counted |
| `flight.trajectoryLoading` | `UNDRIVEN` | Which flying craft AxionEngine is asked to load the path of. Such a craft waits for a chunk that is not ready and goes on with all its speed; without it, it enters the chunk, leaves the world until the chunk is ready and then comes back with its speed. `UNDRIVEN`: craft whose path nothing loads yet, because no player holds the driver seat or because they are not an AxionEngine vehicle; `ALL`: driven ones too; `OFF`: none. A craft held by `flight.holdUnmanned` is never asked for. A mod decides craft by craft with a `TrajectoryLoadingRule`. The cost is chunks: those AxionEngine holds for each craft (`chunks_per_vehicle` of its own `axion-server.toml`, 192 at most unless changed), and their neighbours. Measured on an empty world, one craft: 300 to 900 more chunks loaded around a player and no difference in tick time; a craft that flies on with nobody near (`flight.holdUnmanned` off) keeps about 1600 chunks loaded that would not be, and adds 5 ms to the median tick. Needs `world.trajectory.allow_api` in the settings of AxionEngine; refused, the log says so once |
| `flight.trajectoryTicks` | `100` | Ticks each of these requests lasts, from 2 to 1200; it is renewed at half of it and withdrawn as soon as it is not needed |
| `flight.recallSeconds` | `2` | Seconds a player may stay in a flight zone without being seated or carried by a craft before being put back aboard, or sent to their respawn point; `0` never does it. Creative and spectator players are left alone, and a mod may cancel `FlightStrayEvent` |
| `flight.entryFactor` | `1.2` | A flying craft closer to the centre of a body with a surface than this many radii enters its atmosphere (`AtmosphereEntryEvent`). A body writes its own: component `eriniumspace:atmosphere_entry`, `factor` |
| `flight.entrySpeed` | `20` | Fastest downward speed, in m/s, a craft keeps on arriving on a surface. Per body: `speed`; per entry: `AtmosphereEntryEvent.setVelocity` |
| `flight.levelOnEntry` | `true` | Put a craft level, keeping its heading, as it arrives on a surface. Per body: `level`; per entry: `AtmosphereEntryEvent.setOrientation` |
| `flight.takeoffTicks` | `10` | Ticks without ground contact before a craft can be said to take off (`TakeoffEvent`) |
| `flight.takeoffHeight` | `2` | Blocks a craft must gain over its last place on the ground to take off |
| `flight.landingTicks` | `10` | Ticks of ground contact after a flight before a craft has landed (`LandingEvent`) |
| `clock.maxRate` | `100000` | Highest number of universe seconds per real second that can be asked for |
| `clock.policy` | `eriniumspace:elapsed` | What happens to universe time while the server is stopped: `eriniumspace:elapsed` (as if it had kept running), `eriniumspace:paused` (resumes where it was), or a policy a mod registers |
| `dimensions.clockTicks` | `1` | Server ticks between two readings of the clock (`LevelClock`) of each world that has one, from 1 to 1200. Time that runs at another pace than Minecraft's reaches clients every 20 ticks whatever this is: a client advances its own time by one tick per tick in between |
| `dimensions.weatherTicks` | `100` | Server ticks between two readings of the weather law (`LevelWeather`) of each world that has one, from 1 to 12000. Minecraft keeps the weather the engine set for twice this long, so a mod that stops the server's tick does not see it change on its own |
| `dimensions.sleepSkipsClockedNights` | `false` | `true`: sleeping skips the night in a world whose time follows a clock. `false`: it does not, because the engine would set the time back at once |
| `dimensions.maxCreated` | `64` | Most worlds the engine may have created during play (`DimensionService.create`), the unloaded ones counted and the removed ones not, from 0 to 100000. Beyond it a creation fails with `limit_reached`, unless `surfaces.reclaimUnvisited` is on and a surface world nobody visited or changed can be taken back (see *Surface worlds created on demand*). A starting value, not measured on a real server |
| `dimensions.maxLoaded` | `16` | Most **created** worlds loaded at once, from 0 to 1000 (the datapack worlds Minecraft loads are not counted). Beyond it a creation or a `load` fails with `limit_reached`, unless `surfaces.evictWhenFull` is on and an idle surface world can be unloaded to make room (see *Surface worlds created on demand*); otherwise unload one first. Each loaded world costs memory and its chunks cost ticks. A starting value: one measure of an empty world is in the plan of lot 3 |
| `dimensions.unloadIdleSeconds` | `600` | Seconds a **surface world the engine created** (a `template` or `provider` surface) stays loaded with nothing holding it before the engine unloads it, from 0 to 1000000, `0` for never. Nothing holding it means: no player, no chunk hold, no AxionEngine craft, no construction job, no passage, no vehicle landed on it or travelling to its surface. A vehicle flying within `surfaces.prepareFactor` radii of the body also keeps the world open (each look of the engine counts it as in use), so a vehicle circling a body does not make its world close and reopen. The engine unloads on its own only the worlds of surfaces that name a `template` or a `provider`: a world a mod created for a surface with neither is the mod's (`SurfaceService.unload` still unloads it on request). Unloading saves the world and keeps its folder; asking for the surface again opens it as it was. A `keep_loaded` surface and a datapack world are never unloaded by the engine. A starting value, not measured on a real server |
| `surfaces.prepareFactor` | `3.0` | A flying vehicle closer than this many radii to the centre of a body whose surface has no world yet makes the engine create that world, from 1 to 1000. Keep it at least `flight.entryFactor` (1.2) so the world is there when the descent starts; the world appears a few ticks after the request, so raise it for a very fast vehicle. A starting value, not measured |
| `surfaces.watchTicks` | `20` | Server ticks between two looks of the engine at the worlds of surfaces (which vehicle is near a body, which world is idle, laying declared laws, finishing an interrupted creation), from 1 to 12000. The cost of a look follows the number of **loaded** worlds, not the number of bodies. Also the delay granularity of `dimensions.unloadIdleSeconds` |
| `surfaces.retrySeconds` | `30` | Seconds before the engine asks again for a surface world whose creation failed, from 1 to 86400. An explicit `SurfaceService.prepare` is never held back by it |
| `surfaces.evictWhenFull` | `true` | When `dimensions.maxLoaded` is reached and a surface world must be created or opened, the engine first unloads the surface world (template or provider) that has been idle the longest, if one has been idle for `surfaces.evictGraceSeconds`. Unloading saves the world and keeps its folder, so nothing is lost; the evicted world comes back on demand. A world with a player, a chunk hold, a craft, a vehicle, a passage or a construction job, a `keep_loaded` surface, and any world not made from a template or provider, is never taken. `false`: the creation fails with `limit_reached` as before |
| `surfaces.evictGraceSeconds` | `30` | Seconds a surface world must have been idle before eviction or reclaim may take it, from 0 to 1000000, so that a world just created or just asked for is not taken to make room for the next one |
| `surfaces.reclaimUnvisited` | `false` | **Removes worlds: off by default.** When `dimensions.maxCreated` is reached and a surface world must be created, the engine removes (folder set aside, as `DimensionService.remove`) a surface world made from a template or provider that nobody ever visited or changed: its surface is `GENERATED`, no player, hold, craft, vehicle, passage, region or construction job ever kept it in use since it was made, it is idle for `surfaces.evictGraceSeconds`, and it is not `keep_loaded`. It is remade identically from its template and seed when asked for again. A `MODIFIED` world, a visited world, and a world of a surface without template or provider are never removed by the engine. The record of "visited" is kept with the world; surfaces recorded by an engine that did not keep it count as visited. `true` is for a server that would rather lose an untouched, reproducible world than refuse a new one |
| `chunks.maxPerOwner` | `256` | Most chunks one owner may hold loaded without a player (`ChunkHoldService`), counted in **chunks** (a 4 x 4 hold is 16), from 0 to 10000000, `0` for no limit. Beyond it a hold fails with `limit_reached`. A starting value, not measured |
| `chunks.maxTotal` | `1024` | Most chunks held loaded without a player, all owners together, from 0 to 100000000, `0` for no limit. Beyond it a hold fails with `limit_reached`. A chunk that ticks costs its ticks, one that only loads costs memory. A starting value: one measure of 100 empty chunks is in the plan of lot 3 |
| `chunks.allowTicking` | `true` | `false`: a hold that gives its chunks their full chunk ticks (random ticks, spawning) with no player near is refused with `not_allowed`; holds that only keep chunks loaded stay possible |
| `chunks.laidPerTick` | `4` | Chunk tickets laid per server tick for the holds asked for, from 1 to 10000. Forge loads a chunk completely at the instant its ticket is laid, so a big hold laid at once would freeze the tick. A starting value, not measured on a real server |
| `protection.enabled` | `true` | Keep closed parcel spaces to operators outside regions |
| `protection.guardDirectChanges` | `true` | In region types that ask (`guardsModChanges`), also judge blocks a mod changes directly, without a Forge event; refuse them in a zone a construction job holds. With no type asking and no job running, nothing is watched |
| `protection.priority` | `NORMAL` | Priority (`HIGHEST`, `HIGH`, `NORMAL`, `LOW`, `LOWEST`) of the engine's listeners on Forge's events (breaking, placing, using, pistons, explosions, projectiles, mob griefing...), read when the server starts. The engine registers them when the server starts, so at the same priority it runs after the mods that registered at load. A listener never receives an event another mod has cancelled: that refusal or claim stands. A mod that allows by force (`Event.Result.ALLOW`) **before** the engine does not lift a region's refusal, the engine sets `DENY` after it; one that runs **after** the engine does lift it. `LOWEST` makes the engine the last word on these results (but it then sees the events of mods at every other priority, and a mod also at `LOWEST` and registered later still wins); `HIGHEST` the first. Not measured with a real claim mod |
| `structures.maxVolume` | `1000000` | Most places (blocks of the box, air and empty ones included) a capture or an import may cover, from 1 to 2147483639 (a plan is one Java array, two bytes a place). Beyond it: `too_large`. A starting value, not measured |
| `structures.maxEntities` | `1000` | Most entities a plan may hold, captured or imported, from 0 to 2147483647. Beyond it: `too_large`. A starting value, not measured |
| `structures.maxDataBytes` | `16777216` | Most bytes of data one block or one entity may carry into a plan (16 MiB). Over it, a capture keeps the block without its data and a move refuses. A starting value, not measured |
| `structures.maxFileBytes` | `67108864` | Biggest plan file written or structure file imported, in bytes (64 MiB), from 1024. A structure file is read no further than this once unpacked. Beyond it: `too_large`. A starting value, not measured |
| `structures.nanosPerTick` | `2000000` | Nanoseconds of each server tick that the running construction jobs (captures, placements, moves, undoing) spend together, from 100000 to 50000000: each job gets its share, never less than 50 microseconds. A bigger zone just takes more ticks. A starting value: no cost per block has been measured |
| `structures.blocksPerTick` | `4096` | Most places one placement or move writes in a server tick, from 1 to 1000000. Beyond the time budget, this is the other brake: a job's batch never goes above it. A starting value, **not measured** |
| `structures.jobsPerOwner` | `4` | Most placements and moves one player may have running at once, from 0 to 10 000, `0` for no limit. Beyond it: `limit_reached`. Code without a player is not counted. A starting value, **not measured** |
| `structures.maxQueued` | `16` | Most placements and moves running on the server at once, all owners together, from 0 to 100000, `0` for no limit. Beyond it: `limit_reached`. A starting value, **not measured** |
| `structures.chunkWaitTicks` | `1200` | Server ticks a capture, a placement or a move waits for chunks that are not loaded (`loadChunks`, or a world that went away) before it gives up, from 1 to 1000000 |
| `universe.seed` | *(empty)* | Seed of the universe, **read once, when the world is created**: an integer, or any text (reduced to a seed). Empty: drawn at random. A world keeps the seed it was born with, because the bodies a generator makes depend on it; if the setting names another one later, the engine says so in the log and ignores it |
| `procedural.generator` | *(empty)* | Identifiers of the system generators that make new cells of the galaxy, separated by commas (mods declare generators, see MODDING.md): each adds its systems to the cell. A mod's generator may also serve by itself. Empty: only those; with none, nothing is generated. Naming one no mod declares keeps the cells already made and makes nothing new until the mod is back; with none of the named ones declared and no other serving, `ProceduralService.realize` fails with `unreachable` |
| `procedural.excludedGenerators` | *(empty)* | Generators that must not make new cells, separated by commas: the way to switch off one that serves by itself. A mod can still use it by naming it in `realize` |
| `procedural.cellLightYears` | `20.0` | Side of a cell of the galaxy grid, in light years, from 0.001 to 1e9. **The value of the first cell stays**: changing it later would move every cell, so a world that has cells ignores the setting and says so in the log |
| `procedural.autoRadius` | `1` | Cells the engine makes by itself around the system of each player and of each destination of a vehicle, checked every second, from 0 to 10. `0`: only when a mod calls `realize`. A starting value, **not measured** |
| `procedural.maxCells` | `4096` | Most cells the universe may keep, from 0 to 1 000 000, `0` for no limit. Cells beyond it are not generated (a throttled warning in the log). A starting value, **not measured** |
| `procedural.cellsPerTick` | `1` | Cells generated per server tick (one turn per generator and cell), from 1 to 1000. The universe is rebuilt **once** per tick that generated any, whatever this is. A starting value, **not measured** |

## Worlds created during play

`DimensionService.create`, `load`, `unload` and `remove` (lot 3) act **at the end of the server tick**, never in the stack
of the caller; the future they return completes then. A created world keeps its folder under `dimensions/<namespace>/<name>`
like any dimension; a removed one has its folder **set aside** under `eriniumspace/removed/<namespace>/<name>-<date>` and
is never deleted (an operator may take it back). The engine writes what it is about to do before doing it, so a stop in the
middle of a creation or a removal is finished at the next start; a world that was loaded when the server stopped is opened
again. A world of a data pack is never unloaded nor removed.

Unloading refuses a world with a player or an AxionEngine craft in it. **Memory:** unloading takes a world off the list of
Minecraft's worlds and the engine removes everything it added (its listener on the border of the Overworld included), and
a world is collected within a fraction of a second to about one second once closed (measured on 25/12 with AxionEngine
`20261225.130226`: 89 ms to 978 ms after the close (337 ms and 119 ms in a full pass), with a craft that flew in it or that was still inside when it closed;
a world that never hosted a craft: about 0.3 s). Earlier AxionEngine snapshots kept a world where a craft had flown in
memory (request D8 in `docs/BESOINS-AXIONENGINE.md`, delivered by AxionEngine on 25/12): with one of them, closing such a world
does not free its memory.

Unloading also refuses a world that a passage (`TransitService`) leaves or enters, and a world in which a freed parcel is
still being emptied (a parcel of an unloaded world waits for the world to be loaded again; one that had to be set aside, see
`regions.eraseWaitSeconds`, does not keep its world). A world where AxionEngine cannot
say which craft are inside (a version that does not list them) is never unloaded nor removed: the engine does not guess.

**An entity where the stored ones cannot be read** (a damaged file under `entities/`) also keeps its world loaded. Minecraft
never writes such a chunk, and its full save waits for it for ever: unloading the world would freeze the server. The log names
these entities: move them out of the chunk or kill them, and the world can go. Those in a freed parcel are removed, as when it is
emptied, and so is what they leave behind. `remove` goes on without them and says so; the damaged file stays as it is in the
folder set aside. If others appear each time, the engine takes them out ten times in a row at most (this number is not a
setting: without an end, a mod that always makes one appear would freeze the server): the world then stays open, `remove`
fails, and asking again goes on from there. **The stop of the
server, and `/save-all flush`, are Minecraft's own and do freeze on such an entity**, in any world, with or without this engine.

**Known limit, not fixed: the folders set aside are never purged and not counted.** `remove` moves the folder of a world to
`eriniumspace/removed/<namespace>/<name>-<date>` and never deletes it. Nothing counts these folders, and
`dimensions.maxCreated` counts the worlds that are not removed, so a mod that creates and removes worlds in a loop grows
the disk without a bound. An operator purges `eriniumspace/removed/` by hand (the server stopped, or at least the folders
no one will take back).

## Surface worlds created on demand

A surface that names a `template` (a world of a data pack) or a `provider` (a mod) has no world when the server starts. The
engine creates it (`DimensionService.create`, so `dimensions.maxCreated` and `dimensions.maxLoaded` count it and refuse with
`limit_reached` at the limit) when a vehicle flies within `surfaces.prepareFactor` radii of its body, when a trip to one of
its points leaves (the arrival waits for the world; if the creation is refused, the vehicle arrives parked, as for a surface
whose world does not exist), when a player or a mod runs `/space surface prepare <body> <surface>` or
`SurfaceService.prepare`. A request that fails is not repeated by the engine for `surfaces.retrySeconds` (30 s).

**At the ceilings.** With `dimensions.maxLoaded` reached, the engine unloads the longest-idle surface world to open another
(`surfaces.evictWhenFull`). With `dimensions.maxCreated` reached, it removes a surface world nobody visited or changed
(`surfaces.reclaimUnvisited`, off by default). In both cases the candidate is judged again at the moment it is taken.

An idle world is unloaded after `dimensions.unloadIdleSeconds` (see above), and one that cannot be (an entity Minecraft cannot
write) is asked again after as long, and lets the next one make room; `SurfaceService.unload` and
`/space surface unload <body> <surface>` unload at once if nothing holds it. A world holding chunk holds, a player, a craft
or a vehicle is never unloaded (the log of the world service says why). A surface where a player placed or broke a block, or
that a mod declared with `SurfaceService.markModified`, is `MODIFIED`: the engine never removes nor regenerates its world;
it may unload it, and its blocks come back with it. `/space surface` lists every surface with its state. A request to unload
is judged twice, when it is made and at the end of the tick: a vehicle that lands, or a `prepare` of the same surface, in
between keeps the world open. A player who disconnected in a world the engine then unloaded finds it reopened when he logs
in again (the engine reopens it while his saved data is read, one world opened per such login); a player whose bed or
respawn anchor is in such a world finds it reopened when he dies. If the world cannot be reopened (removed, or the limit
`dimensions.maxLoaded` cannot be met) he is sent to the spawn point of the Overworld, as before.

**Measured (27/12/2026, test mini PC, the surface template of the example, one run, one value each; the machine was shared with
other sessions and its load was **not** measured: the CPU reading the test took returned 0 % and must not be trusted).**
`SurfaceService.prepare` of a surface world that never existed: **737.9 ms**, from the call to the end of the future, all inside
one server tick (cold: the first world made by that JVM). Unloading it: 20.0 ms, then 5.2 ms and 5.6 ms on the next two rounds.
Opening an unloaded world again: **31.2 ms** and **19.7 ms** (warm). These cover the world itself (level data, registration,
the loaded-world bookkeeping), **not its chunks**, which are generated or read when something loads them, nor the transfer of
a player. What this says about the defaults: an unload that comes too early costs about 20 to 30 ms of server time at the next
visit, so `dimensions.unloadIdleSeconds` (600) is a memory-versus-comfort choice (an empty loaded world measured about 9 MiB,
task 4, noisy), **not a value derived from these numbers**; a first creation blocks one tick for about three quarters of a
second, so it must start well before a vehicle arrives, and whether `surfaces.prepareFactor` (3 radii) leaves enough time
depends on the speed of the vehicles, which was **not measured**. `surfaces.watchTicks` (20), `surfaces.retrySeconds` (30) and
`surfaces.evictGraceSeconds` (30) are policy values and were **not** measured. None of the defaults was changed by this run.

**Real dedicated server (27/12/2026, test mini PC, built jars and AxionEngine `1.0.0-20261226.092924-250`).** The server
starts in 36 to 46 s; `/space check` finds no problem; with `procedural.generator` naming the example's generator, `/space
procedural realize 0 0 0 2` realizes 125 cells (about 254 surfaces to generate, none loaded); `/space surface prepare` makes the
world of one of them; a block set in it and a `save-all flush` later, the server was **killed** (`taskkill /F /T`) in the middle
of a slow `/space base place` in the Overworld; after the restart the log says the job ended "interrupted by a stop of the
server: PLACE undone from its journal" (**this log line is the proof of the recovery**), the source platform is still there,
the planet world opens again with its block, `/space check` finds no problem, and `stop` ends the server cleanly. One run;
heavy load, long runs and a server with players were not tried. **What that run did not prove**, found by the independent
review of task 11: the script checked that the block at the origin of the placement was absent after the restart, but it did not
save the world before the kill, so the block could be absent because it had never reached the disk (a check that cannot fail);
and `/space check` passed on an empty output. The kill interrupted a `/space base place`, not the construction of a place by
the example (`Sites`, the `Pending` path). `tools/serveur-dedie.ps1` was rewritten for this: it saves the world right before the
kill, requires one "undone from its journal" line per interrupted job, requires the line "Space data: no problem found", and
kills the server while **two** placements run (a base placement and the construction of the first asteroid, slowed by the
example setting `siteBlocksPerSecond`), then checks that the next visit builds the asteroid ("the site … is built") and that a
further visit finds it built. **That rewritten script has not been run end to end** (it needs the person who runs it to
accept the Minecraft EULA with `-AcceptEula`; it never copies another project's `eula.txt`); only its syntax and its refusal
of a `-Dir` outside `C:\srv\qa-transient\ModSpatial-QA-*` were checked. The `Pending` path itself is covered by a GameTest
(`SitesGameTests`, the resume of a place whose build a stop had cut).

**What a definition does not redo.** The seed of a created world is taken at its creation (`surface.seed`, else derived
from the seed of the universe and the ids of the body and surface): changing it in the definition later changes nothing
for a world that exists (`/space dimension seed` and `DimensionService.setSeed` change it). The seed of a **datapack** world comes from the definition only the first time the world is recorded.
The day and the weather laws a surface declares are applied once to a world that has none, and the engine remembers what
declaration it laid: a law an operator removes afterwards is not laid again at a restart or a data reload, unless the
declaration in the definition changes; a law set by an operator or a mod is not overwritten, and removing the field from the
definition does not remove the law from a world that has it. A state recorded by a later version of the engine is left on
disk untouched by this one. `DimensionService.remove` on the world of a `MODIFIED` surface is still allowed (it is an explicit
request, the folder is set aside, not erased): the surface is then `GENERABLE` again. **Not covered by an automated test:** a
real restart of the server (the game tests keep one server running; the on-disk format of the states is covered by unit
tests, and the order of the writes by reading the code).

## Chunks held without a player

`ChunkHoldService` (lot 3) keeps rectangles of chunks loaded, and ticking if asked, with no player near: a factory that runs
alone, a station that keeps its blocks. A hold is written to disk **before** the call returns and survives a restart; Forge's
tickets (under the mod id `eriniumspace`, one owner per hold, so they never mix with `/forceload` nor with another mod's) are
only its effect. They are laid `chunks.laidPerTick` at a time in the ticks that follow the request, and judged against the
registry whenever a world loads: a ticket the registry does not know (a stop between the ticket and the registry) is removed, a
registry entry without a ticket (a stop in the other order, a world folder restored from a backup) is laid again.

- **A hold ends** when it is released (`release`, `releaseAll`, `/space holds release <id>`), when its lifetime ends (**real**
  seconds of the machine: an accelerated or skipped universe clock does not shorten it; holds written before 27/12/2026 carried a
  universe time, which means nothing now: they are mostly released at the first check), when the region it was made for is removed, or when its world is removed. It is never released because a player
  came or went.
- **A world that has holds is never unloaded** (`unload` answers `false` and the log says why): its chunks would stop
  running without anyone having said so. Release the holds, or remove the world, which releases them.
- **A world that is not loaded** (a created world that could not be opened, for instance) keeps its holds in the registry,
  suspended: they are laid again when the world opens.
- `/space holds` lists them, with the owner, the zone, whether it ticks and how many seconds it has left (permission level 3).
- A server that stops the engine (`enabled = false`) leaves the tickets as they are: it does not judge what it cannot read.

## Constructions: plans, capture, structure files

A **plan** (`.bp`) is a piece of world kept as a file: the blocks of a box with their states and their block-entity data
(chests, signs, beds…), the entities, named anchors. `eriniumspace/blueprints/<namespace>/<path>.bp` in the world folder, written
whole (a stop leaves the old file or the new one, never half of one), listed in the engine's storage. A capture reads a
zone over many ticks, takes the entities, and writes the file off the server thread. The zone is **locked** while it
does: nothing may change in it (a player, an operator, a machine, a piston, a liquid, fire), and the chunks are held loaded.

The `structures.*` settings are in the table at the top of this page.

**None of the `structures.*` settings is measured**: they are starting values. `nanosPerTick` and `blocksPerTick` have no measured cost per block behind them (the
GameTests check that the lock holds over several ticks and that a batch never goes above `blocksPerTick`, not how fast a zone is read or written; the measure of one 100 000-place placement is in the plan of lot 3, task 8). Raise `maxVolume` knowing the plan is
built in memory (two bytes per place, more with data) and that every chunk of the zone is held loaded for the duration: a
capture of more chunks than `chunks.maxPerOwner` / `chunks.maxTotal` allow is refused `limit_reached`.

- `/space structure list | jobs | capture <id> <from> <to> [overwrite] | delete <id> | import <structure> | export <id> |
  cancel <job>` (permission level 3). `export` writes `eriniumspace/exports/<namespace>/<path>.nbt` in the world folder and
  never anywhere else; `import` reads a structure of a data pack (`data/<ns>/structures/<path>.nbt`), the same files a
  structure block saves. `/space check` lists plans the engine could not match (a file with no notice, a notice with no file,
  a file it cannot read).
- **Refused, before anything is done or locked**: a zone over `maxVolume` or more than `maxEntities` entities (`too_large`),
  a chunk that is not loaded or a zone outside the world (`unreachable`), a name already used without `overwrite`
  (`in_use`), a region of the zone that refuses the player (`not_allowed`; operators pass), **an AxionEngine craft in the
  zone** (`in_use`: AxionEngine cannot copy a craft yet, so a plan would hold half of it; this changes with its M10).
- **Never captured**: players; the entities that do not save (they are named in the job's notes); a block whose data is over
  `structures.maxDataBytes` keeps its state, not its data.
- **A craft that enters the zone during the capture** makes the capture fail (nothing is written), and **a craft whose hull
  reaches the zone but whose entity is outside it is not seen** (AxionEngine does not say how big a craft is).
- A restart: files and notices are matched again at startup, and a capture that was stopped leaves its chunk holds released at
  the next start.

### Placing and moving

A placement writes a plan into the world, a move copies a zone and then erases it; both go over many ticks, in batches, and
**all or nothing**: before each batch is written to the world, what it is about to replace (blocks, block data, entities) is
appended to an **undo journal** (`eriniumspace/jobs/<job>.undo`, in the world folder) and forced to disk, off the server
thread. A job that fails, is cancelled by code or by a listener, or is cut short by a crash or a stop of the server, is undone
from that journal: the zone gets back its blocks, its block data and its entities, and a container is neither duplicated nor
emptied. At the next start the engine undoes every job that did not reach its commit; a move that was cut between its two
phases is undone **on both sides** (never "neither", never "both"). The job's own zone is locked, and its chunks held, until
it is over.

- `structures.blocksPerTick`, `jobsPerOwner` and `maxQueued` are the three settings of this step (table at the top). **They
  are starting values that nobody measured.** `nanosPerTick` is shared between the jobs running together.
- Beside the setting, a request may ask for a gentler `pace(blocksPerSecond)`; it never goes above what the settings allow.
- The disk is checked before anything is written (a rough estimate, itself not measured); a refusal says `limit_reached`.
- Writes are made like Minecraft's `/place`: blocks update their clients and their own shape, **neighbours are not told**
  unless the request asks `updateNeighbors(true)` (without it, a torch whose wall was replaced, a plant on a replaced block,
  a hanging entity whose support was replaced may stay or pop off). Entities are recreated with **new identifiers**.
- A plan block this server does not know is **never placed**; each such block id is named in the result's `skipped`.
  `eriniumspace:void` (a place the plan leaves empty) is never written; air erases only if `replaceNonAir` is true.
- A leash follows when its holder (fence knot or entity) is in the zone; otherwise a move leaves it to Minecraft and a plan
  does not carry it.
- **Limits**: a position written
  inside a block's or entity's data (a command block, a spawner's target, a lodestone) is **not** rewritten for a rotation or a
  move; an entity that walks into a move's source after it was read is neither copied nor erased; **an AxionEngine craft in
  the zone refuses the job** (`in_use`, until AxionEngine's M10).
- **The journal outlives the job until its worlds are saved.** When a job ends in memory (done, cancelled, failed, or a recovery
  that has undone everything), its zone is handed back and its chunks released at once, but its journal is **kept, still
  undoable**, until **every world of its zones has received a Minecraft save event after the end**. Only then is it closed (a
  finished job: the "finished" mark, then the file is deleted; an undone job: the file is deleted, or kept as
  `*.undo.incomplete` if something could not be undone). A crash in that window undoes the whole job at the next start (all
  or nothing). Journals close in order of age when their worlds overlap, so that a restart never replays an older undo over a
  newer job. `/space structure jobs` says how many finished jobs still keep their journal.
  **The disk is waited for.** The save event is posted before the chunks are written, so the engine writes the changed
  chunks at the end of the tick, then waits for the I/O workers of chunks and entities to force them to disk, and only
  then closes the journal. Nothing more is done when no journal waits. Not measured: how long the disk takes.
- A job that cannot finish undoing (a world missing for `structures.chunkWaitTicks` ticks, an error) **keeps its zone locked and its journal**: a
  recovery job with the same identity takes over, undoes what it can (the worlds that are there, each one's zone is handed back
  as soon as it is undone), says in `/space structure jobs` and in the server log what it waits for ("waiting for the world
  X"), and retries. A zone that was not put back as it was is never handed back. A journal the engine cannot read, or a
  header it finds damaged, is kept (`*.undo.incomplete` for a damaged header or an undo with problems) and listed as a
  problem in `/space structure jobs`; **a journal it cannot read does not lock its zone** (nothing says where it is).
- A move **never moves a player**: a player in the zone stays where they are, a player riding a moved entity is set down
  (noted in `skipped`). A move **refuses** a block whose data it cannot carry (over `structures.maxDataBytes`, or that cannot be saved): it fails
  before writing anything. An entity too big or that does not save is left where it is, and named. Entities are taken at their
  turn, alive, and copied and removed in the same step: what is gone by then is not copied. Limit: one tick separates the
  journal's snapshot of a batch from its write.

## Regions and parcel spaces

A data pack or a mod declares a parcel space in `data/<namespace>/eriniumspace/spaces/<name>.json`:
`{"format":1,"dimension":"mymod:void","cell_spacing":4096,"cell_size":512,"floor_y":96}`. Outside its regions such a
dimension is closed to players who are not operators (`"closed": false` opens it). The dimension must not be a
`minecraft:` one: freed cells are emptied before they are used again. The grid is frozen in the world the first time
a region is made in that space.

A region's rules come from its `RegionType`. The innermost region decides and operators pass (unless
`permissions.operator_bypass` or the type says otherwise). Pistons, flowing
liquids, spreading fire, what a liquid turns into, dispensers, droppers and falling blocks are judged like any other
mechanism: by default they act inside the region they start from and not into another one. An explosion spares the
entities of a region as it spares its blocks; players and monsters only if the type protects them. Forge has no event for liquid flow,
fire spread, dispensing nor a falling block landing, so targeted mixins cover them. A modded fluid, fire or dispenser
that replaces the vanilla code is not covered, nor is lightning; mods that write into the world directly are judged only
by the types that ask (`guardsModChanges`).

A region made of parcels stays inside them (`setBoxes` cannot take it elsewhere, unless its type says `mayLeaveCells`)
and keeps all of them until it is removed. What happens then is the type's and the listeners' choice (`MODDING.md`):
emptied (the default), left as they are, or reserved. No box is placed on a parcel that is waiting to be emptied or
reserved. Moving a player with the engine (a transit,
an atmosphere crossing) is never undone by a confining region.

## Flight zones

A flight zone is the dimension craft fly in for one system: empty, without ground, gravity or air. The engine ships
none; a data pack or a mod declares it in `data/<namespace>/eriniumspace/flight/<name>.json`, together with the
dimension itself (ordinary Minecraft `dimension` and `dimension_type` files):

`{"format":1,"dimension":"mymod:flight","system":"eriniumspace:default","cell_spacing":16384,"height":128,"scale":20,"near":2000,"far":4000}`

| Field | Meaning |
|---|---|
| `dimension` | The dimension craft fly in. It must not be the world of a surface |
| `system` | The star system it covers. One zone per system and per dimension |
| `cell_spacing` | Blocks between the origins of two cells. Craft that are far apart in space fly in cells of their own |
| `height` | Height of the origins, at least 8 blocks over the floor of the dimension and under its roof |
| `scale` | Metres of space covered by one block of flight when nothing is near (AxionEngine distance scale) |
| `near`, `far` | Blocks: within `near` of anything a craft moves at scale 1, beyond `far` at the full scale |

For the same room upward, downward and sideways, give the flight dimension a floor at least `flight.recenterHeight`
blocks under `height` (in its `dimension_type`: `"min_y": -2032, "height": 2416` with `height` 128 leaves the whole
default margin, and keeps the roof where the Overworld has nothing built either). Craft, seats and what stands on them
are entities: they work above the roof of the dimension. With a shallower floor the zone still works, with a smaller
vertical margin.

A zone may write its own grouping, every field optional, the `flight.*` setting otherwise: `join_distance`,
`split_distance`, `recenter_radius`, `recenter_height`, and `arrangement`, a `FlightArrangement` a mod declares to place
craft itself instead of the engine.

With the engine's grouping the file is refused, with the reason in the log and in `/space check`, unless
`join distance < split distance < near` and `cell_spacing - 2 * recenter radius - 2 * split distance > far`: two cells
must never slow each other down. With an arrangement of a mod, that is its business.

A zone or a parcel space needs no data pack: `RegisterSpaceEvent.flightZone` and `cellSpace` declare them at load, and
`SpaceService.layouts()` puts or removes them while the game runs (not saved: say it again at each server start). On
the same name, the game wins over the data pack, which wins over the code.

AxionEngine reads its own per-dimension settings file first: a server that sets a distance scale or gravity there for
the same dimension keeps its values, and the engine follows the scale each craft reports.

## Environment

Gravity, air, temperature and radiation at any block or point of space (`SpaceService.environment()`,
`/space environment [pos]`). Anyone may ask about where they stand; naming another block (`pos`) takes
`permissions.operator_level` or the Rank key `eriniumspace.command.environment`, because it would tell a player the air
of a base they cannot see. The engine gives no body any value: a body says what it is like with the
component `eriniumspace:environment`, written by a data pack or a mod.

| Key | Default | Description |
|---|---|---|
| `environment.sampleTicks` | `10` | Ticks for which the answer about a block is remembered. Changes of regions, bodies and these settings are seen at once; a mod whose provider changes its answer asks the engine to forget |
| `environment.disabledProviders` | `[]` | Layers that are skipped: identifiers of environment providers of mods, and `eriniumspace:body`, `eriniumspace:solar`, `eriniumspace:region` or `eriniumspace:zone` for those of the engine. Identifiers of mods that are no longer installed are kept and ignored |
| `environment.gravity.altitudeFalloff` | `true` | Gravity falls with the square of the distance to the centre of the body; `false`: the surface gravity at every altitude |
| `environment.deepSpaceKelvin` | `2.7` | Temperature of a place in space that is in no atmosphere |
| `environment.laws.temperature` | `eriniumspace:diurnal` | The law of day and night from the mean temperature of a body; a mod may register another (`TemperatureLaw`) |
| `environment.laws.sunlight` | `eriniumspace:day` | The sun a place of a surface gets (the hour of the world; a mod's `SunlightLaw` may add latitude) |
| `environment.laws.starlight` | `eriniumspace:nearest` | Which stars light a place (`StarlightLaw`): only the closest one by default |
| `environment.laws.leak` | `eriniumspace:linear` | How a pierced volume loses its air (`LeakLaw`). Like the others, per world or body (see above); a law that does not exist: the engine's, the setting is kept |
| `environment.laws.refill` | `eriniumspace:instant` | How a sealed again volume gets its pressure back (`RefillRule`): at once and free, or a mod's rule, asked once per second (rate, cost, refusal) |
| `environment.thermal.luminosityScale` | `1.0` | Power of a body of luminosity 1, as a share of that of the Sun (3.828e26 W). Only for bodies that declare no `surface_temperature`. A universe with compressed distances lowers it, or declares temperatures: at real power and a few thousand kilometres from a star, derived temperatures are tens of thousands of kelvins |
| `environment.radiation.starDoseAtOneMetre` | `0.0` | Dose rate a star of luminosity 1 gives at one metre, in Sv/h; it falls with the square of the distance. `0`: stars send nothing, only declared `background_radiation` counts |

On the surface of a body, the altitude is `y − zero_y` (sea level by default), turned into metres by the altitude law of
the body; the height of a world limits how far up that goes, which is what the laws are for. Aboard a craft in flight
and in an anchored region, the place is a point of space: a vacuum unless it is in the atmosphere of the dominant body.
In a world that is neither (the Nether, say) the engine says nothing, and every value reads zero.

### Stretched climb

Where a body declares an altitude law, a craft on its surface is told its own distance scale (AxionEngine
`Assembly.setDistanceScale`, every axis): one block of the world is worth the metres the law gives at its height, so a
climb of a few hundred blocks is a climb of kilometres. Its speed stays the real one; only the blocks it covers change.
The engine gives no law: without a declaration, nothing is scaled. The scale is removed as soon as the craft leaves the
surface, the law goes away or the setting is turned off, and when the server stops. What a craft tows gets the same
scale, or AxionEngine would hold the whole set at 1. Bodies of other mods are told through `PilotableBody.stretch`; a
mod keeps a craft at 1 with `stretch(<its own cause>, 1, near, far)`, the smallest scale winning.

The client of a player on such a surface can read the altitude (`ClientSpace.localAltitude()`), for a sky that darkens
or a horizon that bends: the engine draws nothing.

| Key | Default | Description |
|---|---|---|
| `environment.altitude.stretch` | `true` | Scale the distances of craft by the altitude law of the body they are on |
| `environment.altitude.clearanceNear` | `16.0` | Within this many blocks of the ground or of another craft, a stretched craft moves at one metre per block |
| `environment.altitude.clearanceFar` | `64.0` | From this many blocks away from everything, the full stretch of its height applies; it fades in between. At least one block more than `clearanceNear` (raised if lower) |
| `environment.altitude.tolerance` | `0.01` | A craft is told its new scale when it changed by more than this share, `0` for every change |

### Effects on living things and objects

The engine applies what was said, never the zero of a quantity nobody mentioned. Each effect has its switch:

| Value | What is applied |
|---|---|
| `OFF` | nothing |
| `AUTO` | what a zone, a region or a mod's provider says; what a planet or a moon says (its gravity included) if **that body** carries `eriniumspace:environment` (on its surface, or in the space it dominates); in the space between them (the star's) and beyond, if any body of the system carries it |
| `ON` | everything the chain says, the gravity of every body with a surface included |

Turning a switch off, leaving a zone, dying, changing world or disconnecting removes what was put on an entity; nothing
of it is saved with the entity. Fake players (the machines of other mods) are not treated: their mod does what it needs.

- **Gravity** (`eriniumspace:gravity` modifier on `forge:entity_gravity`) for living things; dropped items, arrows,
  falling blocks, primed TNT, experience orbs and the thrown projectiles of Minecraft are pushed every tick, within
  `environment.gravity.maxEntitiesPerTick`, never beyond `environment.gravity.maxSpeed` blocks a tick. Clients are
  told the share of gravity and fall the same way. Objects of other kinds (boats, minecarts, entities of mods) take part
  if tagged `eriniumspace:falls` or designated by a mod (`RegisterSpaceEvent.fallingEntities`); those tagged
  `eriniumspace:keeps_its_gravity` are left alone.
- **Breathing**: where the breathable gas is under `environment.breath.minOxygenKpa`, creatures lose air and drown as
  Minecraft does. The breathable gases are those mods declare (`RegisterSpaceEvent.breathableGas`) and those of
  `environment.breath.gases`; with none, or where the composition is not said, only the total pressure counts. Undead
  (unless tagged `eriniumspace:needs_air`), types tagged `eriniumspace:does_not_breathe`, creative and spectator players
  are not concerned. A mod's `BreathRule` may say otherwise, creature by creature.
- **Cold, heat, vacuum, radiation**: the engine hurts nobody. It computes the exposure of players and vehicles,
  publishes `EnvironmentExposureEvent` and calls the `EnvironmentRule`s of mods, after their `EnvironmentProtection`s;
  radiation accumulates a saved dose (`/space check` reports the ones that cannot be read).

| Key | Default | Description |
|---|---|---|
| `environment.apply.gravity` | `AUTO` | Gravity of places on creatures and falling objects |
| `environment.apply.breathing` | `AUTO` | Air to breathe, and exposure to vacuum |
| `environment.apply.temperature` | `AUTO` | Exposure to cold and heat |
| `environment.apply.radiation` | `AUTO` | Exposure to radiation and the dose |
| `environment.maxSubjectsPerTick` | `256` | Most players, vehicles and creatures looked at in one tick; more are looked at less often than every `environment.sampleTicks` |
| `environment.gravity.maxEntitiesPerTick` | `512` | Most falling objects looked at in one tick, `0` for none; the others are caught up at their turn |
| `environment.gravity.fallDamage` | `true` | A fall counts in proportion to the local gravity |
| `environment.gravity.maxSpeed` | `10.0` | The correction of weight never pushes a falling object beyond this many blocks a tick; a speed already faster is kept |
| `environment.breath.minOxygenKpa` | `10.0` | Pressure of breathable gas under which creatures do not breathe, `0` to never stop anyone |
| `environment.breath.gases` | `[]` | Gases that can be breathed, besides those of mods |
| `environment.thermal.coldBelowKelvin` | `273.15` | Below, a subject is exposed to cold |
| `environment.thermal.heatAboveKelvin` | `323.15` | Above, a subject is exposed to heat |
| `environment.vacuum.belowKpa` | `6.3` | Below this pressure (where body fluids boil), a subject is exposed to vacuum |
| `environment.radiation.decayPerHour` | `0.0` | Sieverts every dose loses per hour the server runs, applied every ten seconds |
| `environment.radiation.maxDose` | `1000.0` | A dose grows no further |
| `environment.radiation.resetOnRespawn` | `false` | A dose survives death; `true` sets it back to zero when a player comes back from death |

Client settings, in `eriniumspace-client.toml`:

| Key | Default | Description |
|---|---|---|
| `environment.client.vacuumSound` | `false` | In a vacuum, the sounds of the world are not heard (music, records and the interface are). The server then sends this client the pressure around it when it changes (5 bytes), and nothing otherwise |
| `environment.client.sky.worldFloor` | `0.25` | How much of the planets and moons stays visible at noon under a full atmosphere, from 0 to 1. The engine draws no sky: it gives this to the mod that does |
| `environment.client.sky.objectFloor` | `0.0` | The same for stars, asteroids, comets and stations |

### What AxionEngine is told, for its craft

AxionEngine does not ask the engine: the engine pushes what its chain says, every `environment.sampleTicks`.

- **Whole worlds**: a gravity, pointing down, and an air. A flight world takes what is said at its middle; with nothing
  said it keeps no gravity, no wind and no air. A surface takes the gravity of its body at its ground, and its air. Any
  other world takes what is said at `(0, sea level, 0)`. Regions and zones are not part of it. A mod's provider takes
  part only through `EnvironmentProvider.applyToWorld`, which says nothing unless the mod writes it: what a provider says
  of one block is never given to a whole world. A world nobody says anything about is not touched. Two surfaces sharing
  a world are pushed only if they agree. Air is given only where a pressure was said (a body carrying
  `eriniumspace:environment`, a mod's provider); gravity and temperature follow `environment.apply.gravity` and
  `environment.apply.temperature`.
- **Other mods' settings**: the gusts another mod set on a dimension through AxionEngine's API, and its wind (also in a
  flight world, where ours only means "no wind"), are kept when the engine pushes or withdraws its own. So are its
  gravity and air where the engine says none. What another mod erased of ours is said again at the next pass. Not
  covered: a value the server's own AxionEngine file hides at that moment.
- **The air of a surface is an approximation.** AxionEngine knows one exponential of the block height, which cannot
  follow an altitude law: the engine picks the one whose largest miss is the smallest, from the ground to the exit of the
  surface. With the law of the example (`near` 50, `far` 150, `scale` 20, an 8,500 m atmosphere), measured: a scale
  height of 794 blocks, off by at most 0.13 kg/m³ (10.7 % of the air at the ground):

  | Blocks above altitude zero | 0 | 50 | 100 | 150 | 200 | 300 | 437 |
  |---|---|---|---|---|---|---|---|
  | The law (kg/m³) | 1.225 | 1.218 | 1.201 | 1.130 | 1.005 | 0.794 | 0.575 |
  | Given to AxionEngine | 1.225 | 1.150 | 1.080 | 1.014 | 0.952 | 0.840 | 0.707 |

- **The gravity of a surface** is that of its ground: it does not fall with altitude for craft.
- **Zones**: the `eriniumspace:environment_override` zones fixed to a world (anchor on the world) that say a gravity, a
  pressure or a temperature become AxionEngine zones (`eriniumspace:zone/<id>`; zones of other mods are never touched).
  Spheres and upright boxes are exact; a turned box becomes its upright box, a shape of a mod the sphere of its radius.
  Zones made of cells (pressurized volumes among them) are never given, whatever their data says: AxionEngine sends its
  zones to clients, and their box would show where a base is. For a craft to feel such a place, declare a box or a
  sphere zone over it. Zones attached to a craft (they would pull on its own hull) or to a point of space are not given,
  and a leaking room gives no air. `/space environment` says what was left out in that world.
- **Radial gravity**: in a flight world, a craft is pulled toward the body that dominates it, by what that body (and the
  providers of mods, `apply(Pose, …)`) say where it is, and so is what it tows without being a vehicle of its own.
  Where an `eriniumspace:environment_override` zone or a region says a gravity at the craft, `0` included, the engine
  does not pull: a zone AxionEngine was given applies its own, and one it was not given (hidden, made of cells, or of a
  point of space) leaves the craft with neither. The zones of the craft itself and of what is docked to it do not count.
  AxionEngine has no radial gravity: a force is pushed every tick, a provisional measure. Which body pulls, how hard
  and by which rules is read every `environment.axion.radialSampleTicks`; the direction of the pull and its fall with
  distance are computed every tick. A vehicle controller still reads a zero gravity there.
- **Orbits**: a craft without thrust in vacuum keeps its orbit (measured in `MESURES-VOL-SPATIAL.md`). The pull is
  aimed `environment.axion.radialLeadTicks` ahead of the craft, to cancel the lag of a force held while the physics
  engine moves the craft in small steps: the default, 11/24 of a tick, is that of AxionEngine's default `sim.fixed_dt`
  (1/60) and `physics.velocity_iterations` (4); for others it is `(1 − 1 / (3 × iterations)) / 2` ticks with 3 steps a
  tick. A definition that declares `physics.linear_damping` loses that share of its speed every second, vacuum or not:
  AxionEngine applies it, the engine does not correct it, so a craft meant to coast declares `0`. A craft that stood
  still in front of chunks not ready gets back, the tick it moves again, the speed the stop took from it.
- **Local gravity** (`environment.axion.localGravity`, off by default): every craft of AxionEngine, vehicle or not, gets
  the gravity the engine says where it is, so that the limits above on gravity (regions, attached and space zones, hidden
  zones, cells, the 64 zones, the altitude) no longer hold; a craft does not feel its own zones. The engine pushes the
  difference with what AxionEngine applies there: it also cancels the AxionEngine zones of other mods at that place. It
  costs one reading per craft every `environment.axion.radialSampleTicks` (not measured at scale). Air is not concerned,
  and a vehicle controller still reads AxionEngine's gravity.
- **Air around a craft in flight**: a craft of a flight world that is inside the atmosphere of the body that dominates
  it is braked by AxionEngine as the same air would brake it on a surface (drag, and the lift of its wings). Each flight
  cell holding such a craft gets one box zone (`eriniumspace:zone/air/<x>_<z>`), with the density and temperature the
  engine says where the lowest of those craft is, the laws and providers of mods included; a declared zone over it keeps
  the last word. A craft higher in the same cell, and the factor of an `atmosphereDragRule`, are set on its own drag
  (modifier `eriniumspace:atmosphere` on `aero.drag` and `surface.<name>.drag`); a lone craft with no rule is not
  touched. Above the atmosphere there is no zone, so an orbit without thrust stays possible. Limits:
  - only the air is updated every `environment.sampleTicks`: a craft that enters a cell feels it up to that much later;
  - a craft that declares no `aero` block has no drag, on a surface as in flight;
  - the factor and the altitude difference reach the drag of the hull and of lifting surfaces of schema 18; the drag of
    older `surfaces` (`cd` × `area`) is that of the air of the cell, and so is the lift of every craft of the cell;
  - a definition that limits its own `aero.drag` range may refuse a factor: the craft then keeps the drag of its file;
  - what a craft tows without being a vehicle feels the air of the cell, not the rule of the craft;
  - the air is that of the whole cell: everything of AxionEngine flying in it feels it, and a vehicle controller that
    computes its own drag from `view.environment()` reads it too, whatever the rule says;
  - the air zones count in `environment.axion.maxZones` and in the 64 zones AxionEngine takes per world, so one world
    holds the air of at most that many cells.
- **Sleeping craft**: AxionEngine does not wake a craft at rest when its gravity changes; the engine does (a zero force)
  for the craft of a world whose gravity changes, and for those in or near a zone that appears, moves, changes or goes.
- Players are not moved by any of this: the engine applies the environment to them itself. The server file of
  AxionEngine wins over what the engine pushes. Without AxionEngine, or with one that has no environment zones, craft
  keep what it gives them.

| Key | Default | Description |
|---|---|---|
| `environment.axion.push` | `true` | `false`: nothing of the environment is given; flight worlds keep no gravity and no air |
| `environment.axion.maxZones` | `48` | Most zones given in one world, the closest to a craft first. AxionEngine takes 64 per world, those of other mods included; the ones it refuses are counted |
| `environment.axion.moveThreshold` | `1.0` | A zone that moved less than this many blocks is not sent again |
| `environment.axion.maxChangesPerRefresh` | `16` | Most zones sent in one refresh of a world (starting value, not measured). New zones go first, then those that have waited longest; `/space environment` says how many wait |
| `environment.axion.hiddenZones` | `false` | Zones hidden from players (data `visible` not `true`) are not given: AxionEngine sends its zones to clients, where a modified client could read their place and gravity. Zones made of cells are never given, even with `true` |
| `environment.axion.densityPerKpa` | `0.01209` | Air density (kg/m³) of one kilopascal: 1.225 kg/m³ at 101.325 kPa |
| `environment.axion.atmosphereDrag` | `true` | The brake of the atmosphere in flight worlds. A mod decides it craft by craft with `RegisterSpaceEvent.atmosphereDragRule` |
| `environment.axion.radialGravity` | `true` | The pull toward the dominating body in flight worlds. A mod decides it craft by craft with `RegisterSpaceEvent.radialGravityRule` |
| `environment.axion.radialSampleTicks` | `5` | Ticks between two readings of that pull, or of the local gravity, for a craft (1 to 200); the force is given, and aimed, every tick |
| `environment.axion.radialLeadTicks` | `0.4583` | How many ticks ahead of the craft the pull is aimed (0 to 20), see above; `0`: from where it is, and orbits slowly climb |
| `environment.axion.localGravity` | `false` | Every craft gets the gravity the engine says where it is, pushed as a force (see above) |

## Space and planetary weather

**The activity of a star** is a number from 0 (quiet) to 1 (the strongest storm): what its law says, plus the strongest
storm a mod added (`SpaceWeatherService.boost`), capped at 1. At the places the star lights (a point of space, or the day
side of a surface with `eriniumspace:environment`), the layer `eriniumspace:solar` multiplies the radiation the star
sends by `1 + radiationGain × activity` (so nothing changes while `environment.radiation.starDoseAtOneMetre` is `0`),
adds `temperatureKelvins × activity` to the temperature, and says the free value `eriniumspace:solar_activity`. A quiet
star says nothing. With the defaults the engine changes nothing.

**Wind, rain and wet ground** are free values of the environment (`eriniumspace:wind_x`, `wind_y`, `wind_z` in m/s,
`rain` and `wet` from 0 to 1) that a provider, a zone or a region of a mod declares. The engine declares none. It gives
them to AxionEngine for its craft: a wind per world and per zone, rain and wet ground over a whole world (through a zone
of the dimension) and per zone. Zones that are never given (cells, hidden) keep their weather for themselves too.

| Key | Default | Description |
|---|---|---|
| `weather.axionEngine` | `true` | Give the declared wind, rain and wet ground to AxionEngine. Needs `environment.axion.push` |
| `weather.solar.law` | `eriniumspace:fixed` | `eriniumspace:fixed` (the activity below), `eriniumspace:seeded_cycle` (drawn from the universe seed, one value per period, joined smoothly), or a law a mod registers. A law that does not exist or fails: `fixed`, reported once, and the setting is kept |
| `weather.solar.activity` | `0.0` | Activity given by `eriniumspace:fixed`, from 0 to 1 (a mod's law or storm may go past 1) |
| `weather.solar.period` | `7200.0` | Seconds of universe time between two draws of `eriniumspace:seeded_cycle` |
| `weather.solar.stars` | `[]` | Stars with their own law or numbers, one line each: `"namespace:star law=namespace:law period=3600 activity=0.5"`. What a line leaves out is taken above; a line that cannot be read is reported and ignored whole |
| `weather.solar.radiationGain` | `1.0` | At full activity, the radiation of the star is multiplied by 1 plus this |
| `weather.solar.temperatureKelvins` | `0.0` | Kelvins added at full activity to the temperature of the places the star lights (may be negative) |

The weather of a Minecraft world that follows the clock of a body is a law of the world (`eriniumspace:clock_linked`,
`docs/MODDING.md`), not a setting.

The example mod has one client setting of its own, in `eriniumspace_example-client.toml`:

| Key | Default | Description |
|---|---|---|
| `sky.replaceSunAndMoon` | `true` | On the ground of a body, the sun and the moon of the game are replaced by the star and the moons of the universe. `false`: the sky of the game is kept, the neighbouring bodies are drawn over it |

## Meteors

The engine makes no meteor fall by itself: a mod or a data-driven event of a mod asks for one (`docs/MODDING.md`,
"Meteors"), or an operator does with `/space meteor spawn <x y z> <vx> <vy> <vz> <mass> <radius> <block>`
(`/space meteor list` and `/space meteor clear` too, level 3).

A meteor flies under the gravity and the air pressure of the environment where it is, slows down and burns off in air,
and on impact digs a crater as an ordinary construction: paced, never through a protected region, cancellable and undone
by cancelling its job. It never loads a chunk: a meteor whose path needs the blocks of a chunk that is not loaded is
given up. A vessel it hits receives an impulse and an event, and is hurt by the energy of the meteor as seen from it
(`meteors.craftDamage`): `damage.pointsPerMegajoule` points for each megajoule, if its mod gave it points, and a dent in its
craft if that has parts that can be hurt.

| Key | Default | Description |
|---|---|---|
| `meteors.maxActive` | `8` | Meteors in flight at once, the whole server, from 0 to 100000; `0`: none can be spawned. Past it, `LIMIT_REACHED`. A namespace a mod gave its own quota (`meteorQuota`) is counted apart |
| `meteors.maxPerChunkRadius` | `3` | Meteors in flight at once within `meteors.areaChunks` of one place (horizontally) |
| `meteors.areaChunks` | `8` | The radius, in chunks, of "one place" for `maxPerChunkRadius` |
| `meteors.craftHitRadius` | `4.0` | A meteor passing this close to the place of a vessel hits it, in blocks, when its mod gives the vessel no shape (`PhysicalProfile`); with a shape, that shape and the radius of the meteor count instead. `0`: vessels are never hit, whatever their shape |
| `meteors.craftDamage` | `true` | A meteor hurts the vessel it hits, and the region whose blocks it hits, by its energy (`damage.pointsPerMegajoule`). `false`: a push and an event, unless a listener of `MeteorVehicleHitEvent` gives points. Nothing has any point until a mod declares some |
| `meteors.impulseEfficiency` | `1.0` | Share of the momentum (mass x speed, seen from the vessel) a hit vessel receives as a push. What the hit costs in points is `meteors.craftDamage` |
| `meteors.stopAtEntities` | `false` | A meteor stops on the first player, creature or other entity it meets (no damage either way); a `MeteorEntityHitEvent` listener may decide for each |
| `meteors.unloadedChunks` | `ABANDON` | What a meteor does when its path reaches a chunk that is not loaded: `ABANDON` (lost), `WAIT` (stops there until it is loaded) or `LOAD` (loads it, and its neighbours, for as long as it needs it, its crater included). `MeteorSpec.unloadedChunks` decides for one meteor |
| `meteors.maxFlightSeconds` | `120` | A meteor still flying after this is given up |
| `meteors.maxSpeed` | `2000.0` | Fastest speed a meteor may be asked or become, in m/s; from 1 to 1000000000; a law that moves it further than twice that in a tick gives it up |
| `meteors.densityPerKpa` | `1.225 / 101.325` | Air density, in kg/m³, per kilopascal of the pressure of the environment (1.225 at sea level) |
| `meteors.unsaidGravity` | `9.80665` | Gravity, in m/s², where the environment says none |
| `meteors.unsaidPressureKpa` | `101.325` | Pressure, in kPa, where the environment says none; `0`: no air there |
| `meteors.dragCoefficient` | `1.0` | Drag coefficient of the built-in trajectory |
| `meteors.ablationKgPerJoule` | `2.0E-5` | Kilograms burnt off per joule of drag work, counted on the work the drag really does during the tick (a meteor braked in one tick never burns more than its speed could pay for); `0`: no ablation |
| `meteors.burnedBelowKg` | `1.0` | A meteor lighter than this is burnt up |
| `meteors.craterScale` | `0.04` | Blocks of crater radius per cube root of joule, divided by the cube root of the hardness of the block hit |
| `meteors.maxCraterRadius` | `16` | Widest crater of the built-in law, in blocks of radius, up to 700 (past it a crater no longer fits in a construction plan, one Java array); `0`: no crater. A wide one costs memory and time, and must also fit `structures.maxVolume` |
| `meteors.craterBlocksPerTick` | `0` | Blocks of a crater written per tick at most; `0`: only `structures.blocksPerTick` and the time budget of constructions |
| `meteors.craterRetrySeconds` | `30` | A crater that cannot be placed yet (chunk not loaded, a vessel or another construction there) is retried this long |
| `meteors.destroyBlockEntities` | `false` | Whether a crater may remove blocks that hold data (chests, machines); their content is then lost |
| `meteors.announce` | `true` | Tell the players of a world where each meteor is, so a mod can draw it from far (`ClientSpace.meteors()`) |
| `meteors.announceTicks` | `20` | Ticks between two positions sent for an announced meteor |

## Zones

A zone is a shape around a place that does something: a radiation belt, a nebula, a debris field. The engine says who is
inside; the zone's type, declared by a mod (`RegisterSpaceEvent.zoneType`), says what happens (`onEnter`, `onLeave`,
`onTick`, and `ZoneEnterEvent`/`ZoneLeaveEvent` on the Forge bus). Shapes are `eriniumspace:box`
(`{"min":[x,y,z],"max":[x,y,z]}`), `eriniumspace:sphere` (`{"radius":r}`), `eriniumspace:cells` (unit cubes,
`{"runs":[x,y,z,n, ...]}`: `n` cells from `x`, at most `environment.volume.maxBlocks` for a zone made in the game) and
those of mods, in metres from the place of the zone, turned with it.

A zone is anchored to something of the universe (a body, a vehicle, a region) or to a Minecraft world
(`eriniumspace:level`, key: the dimension; offsets are then blocks). A block on a surface is at the centre of its body for
the zones of space. A zone anchored to a landed vehicle stays around it in its world.

A player is where their feet are. Who is inside is read every `environment.sampleTicks`: each crossing is told once, `onTick` runs at each reading, and
nothing is saved, so a restart, a respawn or a new connection enter again. Dead players are outside.

Data packs declare zones in `data/<pack>/eriniumspace/zones/<name>.json`:

```json
{"format": 1, "type": "mod:belt",
 "anchor": {"around": {"kind": "eriniumspace:body", "key": "mod:planet"}},
 "shape": {"type": "eriniumspace:sphere", "params": {"radius": 5000}},
 "data": {"Dose": 2.5}}
```

(`anchor.motion` takes a motion law like bodies do; `shape.version`, `data_version` and `priority` are optional.)

Where zones overlap, the highest `priority` has the last word (a whole number, negative too, 0 by default), then the
smallest. A mod changes it with `ZoneService.setPriority`.

A zone of a data pack can be moved, reshaped, given other data or another priority, and removed, like one made in the
game. The changed version is saved and replaces the file's, across reloads and restarts, even if the pack changes;
`/space zone restore <id>` (`ZoneService.restore`) forgets it and reads the file again. Zones made in the
game (`SpaceService.zones()`, `/space zone create`) are saved; one whose type comes from a mod that is gone is kept and
does nothing.

`/space zone list [page]` (ten zones a page) and `/space zone info <id>` (long values are cut) take the operator level (`permissions.operator_level`) or the Rank key
`eriniumspace.command.zone`; `create`, `remove`, `move` and `restore` take level 3. `create <type> sphere <radius>` and
`create <type> box <x> <y> <z>` put the zone where the command is run, fixed to that world; zones of space are made by
data packs and mods.

| Key | Default | Description |
|---|---|---|
| `environment.zones.maxPerOwner` | `256` | Zones one owner may have among those made in the game, `0` for no limit |
| `environment.zones.maxTotal` | `4096` | Zones made in the game, all owners together, `0` for no limit; zones of data packs are not counted |

### Zones with their own environment

The engine's zone type `eriniumspace:environment_override` gives the points inside it their own values, after the body
and the regions and before the providers of mods (layer `eriniumspace:zone`). Its data: `gravity` (m/s²), `pressure`
(kPa), `temperature` (K), `radiation` (Sv/h), `composition` (`{"ns:gas": share}`) and `values`
(`{"ns:quantity": number}`). What is absent is not said, and impossible values are ignored. Where several overlap, the
highest priority then the smallest has the last word. A zone type of a mod may change the conditions of what is inside
it too (`ZoneType.changesEnvironment`, [MODDING.md](MODDING.md), "Zones"). Clients are told nothing of these zones, their shape would show where a base is: add
`"visible": true` to the data to send one (volumes are never sent). Artificial gravity is a zone of this type with `gravity` only; direction is not oriented yet.

```json
{"format": 1, "type": "eriniumspace:environment_override",
 "anchor": {"around": {"kind": "eriniumspace:level", "key": "minecraft:overworld"},
            "motion": {"type": "eriniumspace:fixed", "params": {"x": 0.5, "y": 64.5, "z": 0.5}}},
 "shape": {"type": "eriniumspace:sphere", "params": {"radius": 8}},
 "data": {"gravity": 1.6}}
```

## Sealed volumes

A mod pressurizes a room with `SpaceService.volumes().pressurize(level, inside, environment)`: the engine walks the
blocks from `inside` through the faces that let air through, and refuses the room if the air can get to the open sky, out
of the world, into a chunk that is not loaded, or is more than `environment.volume.maxBlocks` blocks. A face holds the
air when it is full (a closed door does on the side it covers, an open door does not); mods add their own rules
(`RegisterSpaceEvent.airtightRule`). The room is a zone of the type above, saved with the others, its shape the blocks of
air found.

It is checked again every `environment.volume.recheckSeconds`, and shortly after a block is broken or placed, a piston
moves or an explosion destroys blocks in or around it (`environment.volume.watchPistonsAndExplosions`). A liquid, a door,
fire or a block a mod writes is only seen at the next check, or at once when a mod asks
(`VolumeService.recheck`). Holed or too big, it keeps its
blocks and its gravity, but its pressure moves towards the pressure around it, `environment.volume.leakPerSecond` kPa a
second; once there, its composition and temperature are gone too. Where nothing says a pressure around it (an ordinary
Minecraft world), there is nothing to move towards: the volume stops saying its air at once. Repaired, it has its values back at once, unless a mod's
`RefillRule` is chosen (`environment.laws.refill`), which decides the rate, the cost and may refuse. A room that grows or
shrinks while staying sealed changes shape; a part cut off from the block the volume was pressurized from is left out.
A volume whose chunks are not loaded keeps its state: nothing is ever loaded for it. A volume follows its blocks: it
cannot be moved or reshaped as a plain zone (`/space zone move` refuses it), only released. A world where a zone made
in the game, a data pack zone changed in the game or a volume is fixed cannot be removed until they are (other zones of
data packs do not count).

Only what the environment given to `pressurize` says is imposed (`Environment.says`): conditions read at a place and
changed with `toBuilder()` leave unsaid what nobody had said there.

| Key | Default | Description |
|---|---|---|
| `environment.volume.maxBlocks` | `20000` | Most blocks of air a sealed volume may have, and most cells of an `eriniumspace:cells` zone made in the game, from 1 up; millions of blocks cost memory and time |
| `environment.volume.recheckSeconds` | `5` | A volume is checked again after this many seconds |
| `environment.volume.minRecheckTicks` | `10` | A volume where a block was broken or placed is not checked again sooner than this |
| `environment.volume.blocksPerTick` | `20000` | Blocks of volumes checked in one tick; a volume started is finished, the others wait |
| `environment.volume.watchPistonsAndExplosions` | `true` | A piston or an explosion near a volume has it checked again once the blocks have moved. It costs one look at each volume per piston move or explosion; the checks themselves stay within `blocksPerTick` and `minRecheckTicks` |
| `environment.volume.leakPerSecond` | `10.0` | Kilopascals a leaking volume moves towards the pressure around it every second; `0` keeps its pressure |

## Permissions and limits per owner

**Forge permissions**, for any permission manager (LuckPerms…). Without one, none is granted and `permissions.operator_level`
and the settings decide.

| Node | Type | Effect |
|---|---|---|
| `eriniumspace.admin` | boolean | Counts as operator |
| `eriniumspace.command.<name>` | boolean | Use one administration command: `environment`, `zone`, `sector`, `event` (and `scenario`), `time`, `dimension`, `surface`, `holds`, `craft`, `procedural`, `meteor`, `structure`, `stats`, `check`, `backup`, `dock`, `undock`, `links`, `energy` |
| `eriniumspace.limit.vessels`, `.regions`, `.zones`, `.chunks`, `.structure_jobs` | integer | This player's limit: `-1` none, `0` nothing. Unset: the Rank key or the setting decides |

A limit of an owner is decided, in order, by a mod's rule (`RegisterSpaceEvent.ownerLimit`, any owner, teams included),
then for a player by the Rank key, then by the Forge node, then by the setting.

**Erinium Rank Renewed** is optional. When it is there, these keys are declared:

| Key | Type | Effect |
|---|---|---|
| `eriniumspace.admin` | boolean | Counts as operator |
| `eriniumspace.vessel.max` | integer | Vehicles this player may own; `-1` (default) keeps `limits.vesselsPerOwner`, `0` forbids |
| `eriniumspace.region.max` | integer | Regions this player may own; `-1` (default) keeps `limits.regionsPerOwner`, `0` forbids |
| `eriniumspace.command.<name>` | boolean | Use one administration command, same names as the Forge nodes above |
