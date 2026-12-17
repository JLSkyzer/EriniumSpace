# Adding content to Erinium Space

Everything below goes in a data pack or in the `data/` folder of a mod. The bundled files under
`space-mod/src/main/resources/data/eriniumspace/` are working examples.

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

The shuttles, stations and sky that still ship in this jar (they move to the example mod later) only understand a
single tree of Kepler orbits in the default system, one surface per body, and read the appearance from the components
`eriniumspace:colors` (`color`, `secondary_color`) and `eriniumspace:atmosphere` (`height`, `color`).

## Star systems

`data/<namespace>/eriniumspace/systems/<name>.json`: `format` (`1`), `name`, `position` (`[x, y, z]` in light
years), `components`. The system `eriniumspace:default` exists without being declared.

## Asteroid fields

`data/<namespace>/eriniumspace/fields/<name>.json`

| Field | Meaning |
|---|---|
| `format` | `1` |
| `name` | Shown to players |
| `around` | Id of the body the belt circles |
| `radius`, `width`, `height` | Mean orbit radius, spread across it, spread above and below it |
| `period` | Time for one turn |
| `count` | Number of asteroids, at most 5000 |
| `min_size`, `max_size` | Radius of an asteroid, in blocks (whole numbers) |
| `rock` | Block they are made of |
| `ores` | List of `{ "block": id, "chance": number }`, the share of blocks replaced by that ore |

Each asteroid is computed from the field id and its number: it has the same place, shape and ores in every session.
It only becomes real blocks when a player first steps out on it. Changing a field changes the asteroids nobody has
visited; visited ones keep their blocks.

## Zones

`data/<namespace>/eriniumspace/zones/<name>.json`: `format` (`1`), `name`, `around`, `radius`, `warning`.

A player in space gets the warning when entering the sphere of that radius around the body.

## Wreck loot

Replace `data/eriniumspace/loot_tables/chests/wreck.json`, a standard Minecraft loot table.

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

## What is not extensible yet

Station blocks, shuttle design and the map screen have no extension point.
