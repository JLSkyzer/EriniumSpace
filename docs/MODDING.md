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

## Event types (Java)

Register during mod setup:

```java
fr.eriniumgroup.space.server.SpaceEventTypes.register(new EventType() {
    public Id id() { return new Id("mymod", "meteor_shower"); }
    public double interval() { return 7200; }
    public double duration() { return 600; }
});
```

- The announcement is the translation key `event.mymod.meteor_shower`; its `%s` is the body name when the event has
  a place.
- Override `place(universe, random)` to put it near a body. Use only the `Random` given, so that events caught up
  after a server was stopped match the ones it would have produced live.
- `/space event start mymod:meteor_shower` triggers one.

Registering the same id twice throws.

## What is not extensible yet

Station blocks, shuttle design and the map screen have no extension point.
