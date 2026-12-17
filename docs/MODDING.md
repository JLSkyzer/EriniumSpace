# Adding content to Erinium Space

Everything below goes in a data pack or in the `data/` folder of a mod. The bundled files under
`space-mod/src/main/resources/data/eriniumspace/` are working examples.

A file that cannot be read is reported in the server log and skipped; `/space bodies` lists what was rejected. The
others still load. `/reload` applies changes to a running server.

Distances are blocks of the space dimension, durations are universe seconds, angles are degrees.

## Celestial bodies

`data/<namespace>/eriniumspace/bodies/<name>.json`, identified as `<namespace>:<name>`.

| Field | Required | Meaning |
|---|---|---|
| `format` | yes | `1` |
| `name` | yes | Shown to players |
| `type` | yes | `star`, `planet` or `moon` |
| `parent` | unless it is the star | Id of the body it orbits |
| `orbit` | with a `parent` | `semi_major_axis`, `eccentricity`, `inclination`, `ascending_node`, `argument_of_periapsis`, `mean_anomaly_at_epoch`, `period` |
| `radius` | yes | Size in the sky |
| `surface_gravity` | yes | Relative to the Overworld; informative for now |
| `sphere_of_influence` | yes | Informative for now |
| `rotation_period` | yes | |
| `color` | yes | `#rrggbb` |
| `secondary_color` | no | Second shade of the disc |
| `atmosphere` | no | `height`, `color` |
| `surface` | no | `dimension`, `landing` (`[x, y, z]`): makes the body landable |

A `surface` needs a dimension that exists (`data/<namespace>/dimension/…`); see `moon` and `cinder`.
Minecraft only creates a data pack dimension when the world is loaded with the pack, so restart the server after
adding one.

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
