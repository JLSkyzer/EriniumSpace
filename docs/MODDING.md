# Adding content to Erinium Space

Erinium Space is an engine: its jar holds no planet, no block, no screen and no sky. Without a mod or data pack that
declares something for it, it sleeps. Everything below goes in a data pack or in the `data/` folder of a mod. The files
of the example mod, under `space-example/src/main/resources/data/eriniumspace_example/`, are working examples. The Java
side is in [`api/README.md`](api/README.md), the settings in [`CONFIGURATION.md`](CONFIGURATION.md).

A file that cannot be read is reported in the server log and skipped; `/space bodies` lists what was rejected. The
others still load. `/reload` applies changes to a running server.

Distances are metres (one block of the space dimension), durations are universe seconds, angles are radians.

## Celestial bodies

`data/<namespace>/eriniumspace/bodies/<name>.json`, identified as `<namespace>:<name>`. An unknown field is refused,
so a typo is reported instead of ignored.

| Field | Required | Meaning |
|---|---|---|
| `format` | yes | `1` |
| `radius` | yes | Radius in metres |
| `name` | no | A string shown as is, or `{ "key": …, "fallback": … }` to translate it. Default: the key `body.<namespace>.<path>` |
| `type` | no | Any id; `eriniumspace:planet` by default. `eriniumspace:star` and `eriniumspace:moon` are the other suggested ones |
| `parent` | no | Id of the body it moves around; without one it moves around the origin of its system |
| `system` | no | Id of its star system; `eriniumspace:default` by default |
| `motion` | no | `{ "type": id, "params": {…}, "version": n }`; without it the body does not move |
| `gravity` | no | Surface gravity in m/s², `0` for none |
| `sphere_of_influence` | no | Radius in metres within which it dominates |
| `rotation_period` | no | Length of its day in seconds |
| `luminosity` | no | Light it gives, an ordinary star being `1`; `0` for none |
| `surfaces` | no | List of landable surfaces, see below |
| `components` | no | `{ "<namespace>:<key>": any JSON }`, data the mod owning the key understands |
| `component_versions` | no | `{ "<namespace>:<key>": n }`, version of the shape of a component; `0` when absent |

A surface is a box of a dimension. A body may have several, and several bodies may share a dimension with boxes that
do not overlap (the overlapping surface of the later id is dropped).

| Field | Required | Meaning |
|---|---|---|
| `dimension` | yes | Dimension id |
| `entry_y` | yes | Height at which one arrives |
| `exit_y` | yes | Height above which one leaves for space; strictly above `entry_y` |
| `id` | no | Unique within the body; `eriniumspace:surface` by default |
| `box` | no | `[minX, minY, minZ, maxX, maxY, maxZ]`; the whole dimension by default |
| `arrival` | no | `[x, z]`, default point of arrival; the middle of the box by default |

Motion types provided by the engine:

| Type | Parameters |
|---|---|
| `eriniumspace:fixed` | `x`, `y`, `z` in metres, in the frame of what it is attached to |
| `eriniumspace:kepler` | `semi_major_axis`, `period`, and optionally `eccentricity` (below 1), `inclination`, `ascending_node`, `argument_of_periapsis`, `mean_anomaly_at_epoch` |
| `eriniumspace:hyperbolic` | `semi_major_axis` (positive), `eccentricity` (above 1), `mean_motion` (radians per second), and optionally the four angles |

A motion type that no loaded mod declares is kept, and the body simply has no position.

A `surface` needs a dimension that exists (`data/<namespace>/dimension/…`); see `moon` and `cinder`.
Minecraft only creates a data pack dimension when the world is loaded with the pack, so restart the server after
adding one.

Bodies can also be added, changed and removed while the game runs, with `SpaceApi.require(server).bodies()`; the
change is kept with the world. The example does it with `/space moonlet add <name>`.

## Star systems

`data/<namespace>/eriniumspace/systems/<name>.json`: `format` (`1`), `name`, `position` (`[x, y, z]` in light
years), `components`. The system `eriniumspace:default` exists without being declared.

## Spaces

`data/<namespace>/eriniumspace/spaces/<name>.json` says where regions that need a parcel of their own are laid out.

| Field | Required | Meaning |
|---|---|---|
| `format` | yes | `1` |
| `dimension` | yes | An existing dimension, usually an empty one declared by the same pack |
| `cell_spacing` | yes | Distance between the origins of two parcels, in blocks |
| `cell_size` | yes | Side of the usable part of a cell |
| `floor_y` | yes | Height of a parcel's floor |

The values are frozen in the world the first time the space is used. A freed parcel is emptied before it serves again.

## What the example adds on top

Asteroid belts, radiation zones, colours and atmospheres are not engine concepts: they are components of the example
mod (`eriniumspace_example:asteroid_field`, `radiation`, `colors`, `atmosphere`), read by its own code. A mod does the
same with its own keys, declared with `RegisterSpaceEvent.component`. Its wreck loot is the standard loot table
`data/eriniumspace_example/loot_tables/chests/wreck.json`.

## Space event types (Java)

A space event is something that happens in the universe: a comet, a storm, a wreck drifting by. Register the type on
the mod bus, then ask the service for events or let them happen on their own:

```java
@SubscribeEvent
public static void register(RegisterSpaceEvent event) {
    event.eventType(new SpaceEventType() {
        public Id id() { return new Id("mymod", "meteor_shower"); }
        public double interval() { return 7200; } // 0: only when asked for
        public double duration() { return 600; }
    });
}
```

```java
EventService events = SpaceApi.require(server).events();
SpaceEvent shower = events.request(new Id("mymod", "meteor_shower")).duration(120).start();
events.end(shower.id());
```

- `place` and `data` say where a new event happens and what it carries. Use only the `Random` of the context, so that
  events caught up after a server was stopped match the ones it would have produced live. `catchUp()` tells such an
  event apart.
- `SpaceEventStartEvent` (cancelable) and `SpaceEventEndEvent` are posted on the Forge bus. An occurrence that began
  and ended while the server was stopped goes straight to the history, without either.
- An event whose mod is missing keeps its data and still ends on time.
- `/space event start mymod:meteor_shower` triggers one.

The engine shows and announces nothing about a mod's events.

### Changing a type from a data pack

`data/<namespace>/eriniumspace/events/<name>.json` wins over the code:

| Field | Required | Meaning |
|---|---|---|
| `format` | yes | `1` |
| `type` | yes | Id of the event type |
| `enabled` | no | `false`: it no longer happens on its own. A mod or `/space event start` can still ask for one |
| `interval` | no | Universe seconds between two occurrences, `0` for none |
| `duration` | no | Universe seconds an event of this type lasts |

Two files for the same type: the first by id is used and the other reported.

## What a player's client knows

The server decides. Each player receives, then only the differences of, the star systems, bodies, vehicles, free
objects, regions, events and viewpoint it may see. On the client, `SpaceClientApi.get()` gives this `ClientSpace`:
poses are computed there at the estimated server time, `listen` is told when something changed, and
`requestDestinations` / `requestTravel` are checked again by the server.

What is sent is decided on the server:

- `visibleTo` of the vehicle, object, region and event types, and of every registered `VisibilityFilter` for systems,
  bodies, components and vehicle fields. A rule that throws hides. Hiding a body hides what moves around it and what
  is anchored to it, and the state of a vehicle that is there or going there.
- `clientData` of the types: the only data of yours a client gets. `data()` stays on the server.
- `RegionType.mirrored()`: `RegionView.miniature()` gives the rough shape of the blocks, refreshed as the game saves
  chunks.

Things whose mod is missing are not sent. `DestinationType.anchor` and `TrajectoryPlanner.position` also run on the
client, to place what it sees: keep them free of server-only state.

A passage between worlds is hidden only if asked for: declare a `PassageVeil` in `RegisterSpaceClientEvent` (mod bus,
client only) and name it in `TransitRequest.effect`. The engine asks for `eriniumspace:atmosphere` when entering or
leaving an atmosphere.

## Vehicle bodies and crews (Java)

A `VesselType` names the AxionEngine definition of its body (`definition`), or a mod gives the body itself with a
`VesselBodyProvider`. `PilotableBody` may be implemented by mods: methods added to it later come with defaults.

- **A body is attached** (created, found again, or replaced by `VesselService.repair`): `VesselBodyAttachedEvent` and
  `VesselType.bodyAttached`, once the body is ready. That is where a mod gives fuel (`setEnergy`, `fillEnergy`), cargo or
  controllers back.
- **A lasting body that cannot be found is not destroyed**: `Vessel.bodyMissing`, `VesselBodyMissingEvent`. The vehicle
  takes it back if it shows up; `repair` asks for a new one, and the old one, if it ever returns, is frozen, never
  removed. Only an explicit destruction makes a wreck: AxionEngine saying so, or `VesselService.wreck` called by the mod
  whose provider made the body. A wreck keeps nobody aboard and does not depart.
- **Seats and roles**: a driver seat gives `CrewMember.PILOT` and, for a player, asks for `mayCommand`; other seats give
  `CrewMember.PASSENGER`. `VesselType.role` changes that, per seat. A role of your own, given with `board`, is kept when
  the player moves between seats or rejoins. `VesselSeatEvent.Enter`, `.Entered` and `.Leave` report the seats;
  `VesselLeaveEvent` is only published when somebody actually leaves the crew.
- **Coupling**: `dock` and `undock` take the acting player, both are cancelable, and `BodyLink` can describe another
  vehicle, a loose body (winch load, crate) or a block anchor. The engine body does not couple yet (lot 2, task 8).

## Flight

A vessel flies in the flight zone of its star system (format in `CONFIGURATION.md`): a `Flying` state says around which
reference it is, at which offset in metres, its orientation and velocity, and where its body is in the zone. The engine
reads the path its body makes there, multiplied by `PilotableBody.distanceFactor`, and moves it in space by that much.

- `VesselService.fly(id, around, offset)` puts a vessel in flight at a place in space; on a vessel already flying it
  only moves it there, without touching the world. A vessel without a body gets one from
  `VesselBodyProvider.embodyInFlight`.
- **Your own `PilotableBody` flies like the engine's**: move it as you like, and report `location`, `velocity` (real
  metres per second), `distanceFactor` (metres of space per block), `hold` / `unhold`, `links` (linked craft are moved
  once, together) and `carried`. `moveTo` must leave `location` at the new place as soon as it returns: recentring a cell
  and bringing two craft together are calls to it, and are not counted as flight.
- Craft closer than `flight.joinDistance` share a cell, where blocks and metres are the same between them.
- A craft nobody is aboard or near is held (`VesselType.holdWhenUnattended` says otherwise).
- A player left in the zone without a craft is brought back after `flight.recallSeconds`: cancel `FlightStrayEvent` to
  leave them there (space walks).

## Changing world

A pilotable craft goes from a surface to the flight zone and back with its crew, those standing on it and its state:

- **Out**: above `exit_y`, with a flight zone for the system, `AtmosphereExitEvent` then the craft flies around the body
  at the event's anchor, pushed past the entry threshold if the anchor is under it. An event that sets a destination
  keeps the crew behaviour of a bodiless vessel.
- **In**: a flying craft under `flight.entryFactor` radii of a body with a surface arrives at its arrival column and
  `entry_y`, never on the ground (`AtmosphereEntryEvent` may move the place or refuse).
- `travel`, `park`, `release`, `land` and `fly` take the craft with them; during a trip it waits, held, in the zone.
  Without a flight zone, a craft whose body lasts cannot leave its world (`UNREACHABLE`).
- **A vessel whose craft is between two worlds refuses `travel`, `park`, `release`, `land`, `fly` and `abort` (`BUSY`).**
- Attachments are undone first (`VesselUndockEvent`, cancel it to keep the craft where it is). `EntityTravelToDimensionEvent`
  is posted for AxionEngine craft; cancelling it leaves craft and crew where they were.
- `TakeoffEvent` (cancel it to put the craft back on its last ground place) and `LandingEvent` follow
  `PilotableBody.grounded`.
- **Your own `PilotableBody`**: implement `changeWorld` to be moved with its state. A body that does not, and does not
  last, is released and asked again from its provider in the arrival world; a lasting one stays where it is.

## What the engine leaves to a mod

Vehicles bodies and blocks, what a station is, maps and screens, the sky, what a player hears or reads when something
happens: the engine draws and announces none of it. The example mod is one complete way of doing it.

## When a mod or pack is removed

Its vehicles, objects, regions and events stay untouched in the world; putting it back brings them back, as measured on a
dedicated server. Data written by a newer engine is refused rather than read.

- Nothing of them is shown to clients. While another mod or pack still uses the space, its regions are closed: only
  operators may change anything in them. When nothing declares anything any more, the engine sleeps and protects
  nothing.
- Its blocks become air, as for any Forge mod.
- **Dimensions are a Minecraft limit**: a world whose dimensions came with a removed mod or pack no longer loads, because
  `level.dat` still names their dimension type, biomes and noise settings. Keep those files in a data pack to go on
  without the mod. A player saved in a dimension that no longer exists comes back at the Overworld spawn.
