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
| `gravity` | no | Surface gravity in m/s², `0` for none; negative pushes away (what rests on the ground is lifted) |
| `sphere_of_influence` | no | Radius in metres within which it dominates (see *Which body dominates a place*) |
| `rotation_period` | no | Length of its day in seconds; negative: it turns the other way |
| `luminosity` | no | Light it gives, an ordinary star being `1`; `0` for none |
| `surfaces` | no | List of landable surfaces, see below |
| `components` | no | `{ "<namespace>:<key>": any JSON }`, data the mod owning the key understands |
| `component_versions` | no | `{ "<namespace>:<key>": n }`, version of the shape of a component; `0` when absent |

A surface is a box of a dimension. A body may have several, and several bodies may share a dimension with boxes that
do not overlap (the overlapping surface of the later id is dropped).

| Field | Required | Meaning |
|---|---|---|
| `dimension` | yes | Dimension id |
| `entry_y` | yes | Height at which one arrives. Taken as written: put it above the highest terrain, or a craft can arrive inside a mountain |
| `exit_y` | yes | Height above which one leaves for space; strictly above `entry_y` |
| `id` | no | Unique within the body; `eriniumspace:surface` by default |
| `box` | no | `[minX, minY, minZ, maxX, maxY, maxZ]`; the whole dimension by default |
| `arrival` | no | `[x, z]`, default point of arrival; the middle of the box by default |
| `template` | no | Id of a world of a data pack (`data/<namespace>/dimension/<name>.json`) whose type and generator the engine copies to **create** this surface's world the first time it is needed (see *Worlds of surfaces, on demand*) |
| `seed` | no | The seed of the terrain, a number or a string (read like `/seed`'s input); derived from the seed of the universe and the ids of the body and surface when absent |
| `clock` | no | `{ "law": id, "params": {…} }`, the day law (`LevelClock`) the world gets if it has none |
| `weather` | no | `{ "law": id, "params": {…} }`, the weather law (`LevelWeather`) the world gets if it has none |
| `provider` | no | Id of a `SurfaceProvider` a mod declared, which makes the world instead of `template` |
| `keep_loaded` | no | `true`: the engine never unloads this surface's world; `false` by default |

Motion types provided by the engine:

| Type | Parameters |
|---|---|
| `eriniumspace:fixed` | `x`, `y`, `z` in metres, in the frame of what it is attached to |
| `eriniumspace:kepler` | `semi_major_axis`, `period`, and optionally `eccentricity` (below 1), `inclination`, `ascending_node`, `argument_of_periapsis`, `mean_anomaly_at_epoch` |
| `eriniumspace:hyperbolic` | `semi_major_axis` (positive), `eccentricity` (above 1), `mean_motion` (radians per second), and optionally the four angles |
| `eriniumspace:linear` | a straight line at a constant speed: `x`, `y`, `z` (metres), `vx`, `vy`, `vz` (metres per second) and `since` (the universe time, in seconds, at which it is at `x`, `y`, `z`), all 0 by default, in the axes of the system |

A motion type that no loaded mod declares is kept, and the body simply has no position.

A `surface` needs a dimension that exists (`data/<namespace>/dimension/…`); see `moon` and `cinder`.
Minecraft only creates a data pack dimension when the world is loaded with the pack, so restart the server after
adding one.

### Which body dominates a place

The **dominant body** of a place (`SpaceService.dominantBodyAt`: its atmosphere, its gravity, its sky) is, among the bodies
of its star system whose sphere of influence holds it, the one of **highest priority**, and at equal priority the one of the
smallest sphere. The priority is the component `eriniumspace:dominance`, 0 without it:

```json
"components": { "eriniumspace:dominance": { "priority": 1 } }
```

A mod that needs another law declares a `DominanceRule` (`RegisterSpaceEvent.dominanceRule`). The rules run after the
above, lowest `priority()` first (ties by id); each gets the answer so far and returns it or another body of the same
system, or nothing. A rule is a pure function of the universe it is given, asked on the server and on the clients: it must
not call `dominantBodyAt`. A rule that throws is skipped (logged).

### The axis of a body

The component `eriniumspace:axial_tilt` (`{"tilt": …, "azimuth": …}`, radians) leans the axis of a body; without it the
axis is the `y` of its system. `BodySpin.axis(body)` and `BodySpin.orientation(body, time)` (space-core, the same on both
sides) give it to whoever draws the body or computes what is seen from a point of it. The engine itself places no body and
computes no day or season from the tilt: a `LevelClock` or `LevelWeather` of yours does, if you want that.

**What moves around what** is the business of the motion: a body moves around its `parent` (a body), and an object
(`ObjectService`) is anchored to anything, a vehicle included, with any motion law — a Kepler orbit around a station is a
`Motion.kepler` on `Ref.vessel(id)`.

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

The values are frozen in the world the first time the space is used. A freed parcel is emptied before it serves again,
unless the region type or a listener says otherwise (below).

**What becomes of the parcels** of a removed region:

- `RegionType.releaseCells(region)` answers `ERASE` (default), `KEEP` (free at once, blocks left in place) or `RESERVE`
  (neither emptied nor given to anyone). A `RegionRemoveEvent` listener may change it with `setCells`.
- Reserved parcels are listed by `regions.reservedCells()`, taken back with their content by
  `regions.request(type).inReserved(formerRegionId)`, or freed with `regions.freeReserved(formerRegionId, erase)`.
- While a parcel is emptied, each block (`CellEraseEvent.Block`, with its block entity) and each entity
  (`CellEraseEvent.Creature`) can be kept by cancelling the event; a listener may also take the content of a chest, of a
  chest minecart or of a chest boat first: otherwise it goes with it, nothing falls.
  What is kept stays in the parcel for whoever takes it next. **It is offered again** each time its chunk is emptied again
  (below), and after a player has passed: a listener that keeps a chest and copies what is in it elsewhere must remember
  that it did, or it copies it twice.
- A parcel serves again only once it is emptied; until then a new region is given another one. Only the chunks that were
  fully made are loaded and emptied, two per server tick by default (settings `regions.erase*`, `CONFIGURATION.md`), one
  parcel after another, the smallest first, and never while a player is in it or above it. A parcel of 512 blocks (1,024 chunks)
  nobody entered takes about twenty ticks, one with a hundred chunks made about a hundred ticks, and one that is all made 512
  ticks at least, besides the parcels before it. A chunk that was never fully made is loaded too if entities were sent there.
- What arrives in a parcel while it is being emptied goes too. A player has been in it, or a region that covered a part of it
  goes or is redrawn elsewhere: all of it is gone over again, from its first chunk. An entity comes into a chunk already
  emptied, or a block is placed there where there was air (by what an entity leaves when it is removed, a mod, somebody
  reaching in from outside): that chunk is emptied again. What comes in without leaving its chunk is not seen: the chunks across
  the edge of the parcel, and those a region covers in part, are emptied once more just before the parcel is given.
- Three things are not seen, and go to the next region with the parcel: a whole section of a chunk replaced from outside while
  no player is in the parcel (as some building tools do, without a word to the world); a block that replaces one your listener
  kept (only what replaces air is seen); and what a region made of boxes covers, if that region goes only once the rest of the
  parcel is emptied (the parcel is given to nobody before that, but it is not gone over again).
- Players who keep coming and going delay a parcel for as long as they do, without a limit. Looking at all of it, without anyone
  passing, takes a few seconds for one cell of 512 blocks, one to five minutes for 2 x 2 and **1 h 20 to 5 h 20 for 10 x 10**
  (computed, not timed: the 5.5 million chunks and the 34 to 140 microseconds each of `CONFIGURATION.md`, at 2 ms a tick), and
  the chunks to empty come on top. A chunk that never comes is counted from one visit to the next, as long as there is time to
  reach it in between; once it comes, its count starts from zero again.
- A parcel that cannot be emptied (a file of the world is damaged, an entity of a mod throws when it is removed, or something
  comes back in it each time it is emptied) is set aside: the others go on, nobody is given this one, the log and
  `/space check` say which and why, and it is tried again from its first chunk, so what was put in it meanwhile goes too
  (settings `regions.eraseWaitSeconds` and `regions.eraseRetrySeconds`). It does not keep its world from being unloaded or
  removed; if that world comes back, it is still to be emptied.
- A region may be redrawn outside its parcels if its type says `mayLeaveCells`: the parcels stay its own, and only they
  are emptied when it goes.

## What the example adds on top

Asteroid belts, colours and painted atmospheres are not engine concepts: they are components of the example
mod (`eriniumspace_example:asteroid_field`, `radiation`, `colors`, `atmosphere`), read by its own code. A mod does the
same with its own keys, declared with `RegisterSpaceEvent.component`. Its wreck loot is the standard loot table
`data/eriniumspace_example/loot_tables/chests/wreck.json`.

Its use of the environment, to copy from:

| What | Where |
|---|---|
| Bodies with air, radiation, magnetic shield and sky | `data/eriniumspace_example/eriniumspace/bodies/` |
| A radiation belt (shell shape), a nebula in the flight world, low gravity on Cinder | `.../eriniumspace/zones/` |
| Breathable gas, a helmet (protection and breathing), warnings, storm radiation, a solar law | `common/Hazards`, `server/Suits` |
| Air and gravity in stations and cabins (`RegionType.environment`) | `server/Areas` |
| `/space habitat`: a sealed, pressurized room | `server/Habitats` |
| A storm with conditions, a meteor alert chained to a shower | `server/Events`, `server/Showers` |
| Distant craft, meteor trails, dust in flight, the nebula | `client/ExampleSky`, `client/Nearby` |

**Taking someone else's place.** A second declaration under an id already taken stops the game, naming both mods. To
replace on purpose what the engine or another mod declared — a type, a law, a provider, a rule — declare it inside
`event.replacing(() -> event.vesselType(...))`: yours counts whichever mod comes first, and of two replacements the last
one wins. The server log says each replacement. The one thing that cannot be replaced is the storage of the engine's own
files (`storageBackend` takes a new id, chosen by the setting `storage.backend`).

**Without a declaration.** The engine sleeps when no mod and no data pack gives it anything. A mod that only listens to
its events or calls its services says `event.keepAwake()`.

**Commands and messages.** `permissions.disabled_commands` hides any subcommand of `/space`, or all of it. What the
commands say is sent as translation keys `eriniumspace.command.*` with the English text as fallback: a mod or a resource
pack translates or rewords them (the example mod's `lang` files list every key).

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
- `SpaceEventStartEvent` (cancelable) and `SpaceEventEndEvent` (with its `EndReason`) are posted on the Forge bus. An
  occurrence that began and ended while the server was stopped goes straight to the history, without either.
- `startedAt()` and `endedAt()` give the real dates of an event that began or ended in front of the server.
- An event whose mod is missing keeps its data and still ends on time.
- `/space event start mymod:meteor_shower` triggers one.

The engine shows and announces nothing about a mod's events.

### Conditions and consequences

```java
public final class MeteorShower implements SpaceEventType {
    public List<EventCondition> conditions() {       // to start
        return List.of(EventConditions.playersOnline(1),
                EventConditions.not(EventConditions.inDimension(new Id("minecraft", "the_nether"))));
    }

    public List<EventCondition> whileConditions() {  // to keep running
        return List.of(EventConditions.notWhileActive(new Id("mymod", "solar_storm")));
    }

    public void onTick(EventContext context, SpaceEvent event) {
        // every events.tickSeconds while it runs: spawn the meteors, hurt, whatever the mod wants
    }

    public List<EventChain> onEnd(EventContext context, SpaceEvent event, EndReason reason) {
        return reason == EndReason.EXPIRED ? List.of(new EventChain(new Id("mymod", "debris"), 600)) : List.of();
    }
    // id(), interval(), duration()...
}
```

- `canStart` and `conditions()` are judged once the event's place and data are prepared, before
  `SpaceEventStartEvent`. A false one: the event does not happen. A request throws `SpaceRefusedException`
  (`CONDITION`), a spontaneous occurrence is dropped and the next period tries again, a scheduled one is dropped.
  `EventService.skippedByCondition(type)` counts them since the server started.
- `request(type).ignoreConditions()` skips the conditions of the type, not `events.maxActive`.
- **Your own quota**: `RegisterSpaceEvent.eventQuota(namespace, max)` takes the event types of that namespace out of
  `events.maxActive`; they are only counted against `max` (`Integer.MAX_VALUE`: no limit).
- `EventCondition` is a one-method interface: write your own. A condition that throws is false, even under `not`.
  `EventConditions` offers `allOf`, `anyOf`, `not`, `playersOnline`, `bodyExists`, `afterEvent`, `notWhileActive`,
  `inDimension` and `environmentAt` (the environment at the event's place).
- A `while` condition that turns false ends the event (`CONDITION`); an `onTick` that throws ends it (`ERROR`).
- `onEnd` returns the events that follow. The condition of an `EventChain` is judged when the first one ends; what
  waits is saved as a type, a time and what the chain hands over, never as code, and the conditions of the next type are
  judged when its time comes. A chained event whose mod is missing waits for it. Chains stop at `events.maxChainDepth`.
- **Hand over a place and data**: `new EventChain(type, delay).at(event.anchor().orElseThrow()).with(event.data())` gives
  the next event these instead of what its type would say.
- **Prolong or cut short**: `events.setEnd(id, universeTime)` moves the end of a running or scheduled event
  (`Double.POSITIVE_INFINITY`: until stopped; a time already passed: it ends at the next check).
- The engine checks events, chains and scenarios every `events.checkTicks` server ticks (20 by default, 1 at least).

### Scenarios

A scenario is a list of steps. Each one starts `delay` universe seconds after the previous step's event ended (after
the scenario was started, for the first), as soon as its condition and those of its type hold; until then the
scenario waits. Progress is saved.

```java
event.scenario(new Scenario(new Id("mymod", "invasion"), List.of(
        new Scenario.Step(new Id("mymod", "alert"), 0),
        new Scenario.Step(new Id("mymod", "meteor_shower"), 600, EventConditions.playersOnline(1)))));
```

Start it with `EventService.startScenario(id)` or `/space scenario start <id>`; nothing starts a scenario on its own.

A scenario may run several times at once, under different names (a town, a player, a base):

```java
events.startScenario(invasion, ScenarioStart.named("north-base").at(anchor).with(data));
events.stopScenario(invasion, "north-base");   // stopScenario(invasion) stops every run
```

The place and data given at the start go to the event of every step (`/space scenario start <id> <name>` gives a name
only). Without them, a step takes what its type says, unless it keeps what the previous step's event had:
`new Scenario.Step(type, delay).keepingPlace().keepingData()` (data as they were when that event ended).

A data pack can write one, `data/<namespace>/eriniumspace/scenarios/<name>.json` (id `<namespace>:<name>`, wins over
a scenario of the same id declared in code):

```json
{
  "format": 1,
  "steps": [
    { "type": "mymod:alert" },
    { "type": "mymod:meteor_shower", "delay": 600, "keep_place": true, "keep_data": true,
      "condition": { "all_of": [ { "players_online": 1 }, { "not_while_active": "mymod:solar_storm" } ] } }
  ]
}
```

Conditions of a data pack: `players_online` (number), `body_exists`, `in_dimension`, `not_while_active` (ids),
`after_event` (`{"type": ..., "seconds": ...}`), `solar_activity_at_least` (`{"star": ..., "activity": ...}`), `all_of`,
`any_of` (lists) and `not`. **A mod adds its own** with `RegisterSpaceEvent.eventCondition(id, value -> condition)`; a
data pack then writes `{"mymod:is_festival": <value>}`. A value the mod cannot read, or a condition nobody declares,
drops the file with a message.

### Changing a type from a data pack

`data/<namespace>/eriniumspace/events/<name>.json` wins over the code:

| Field | Required | Meaning |
|---|---|---|
| `format` | yes | `1` |
| `type` | yes | Id of the event type |
| `enabled` | no | `false`: it no longer happens on its own. A mod or `/space event start` can still ask for one |
| `interval` | no | Universe seconds between two occurrences, `0` for none |
| `duration` | no | Universe seconds an event of this type lasts |
| `catch_up` | no | After a long stop, occurrences of this type recreated, the current one included; default `events.catchUp` |

Two files for the same type: the first by id is used and the other reported.

## Settings (Java and data packs)

Every key of [CONFIGURATION.md](CONFIGURATION.md) can be set by a mod; what a mod sets wins over the server file, which
is never written.

```java
// Before the server starts, for the whole server or for one world.
event.setting("environment.thermal.coldBelowKelvin", 150);
event.setting("environment.apply.gravity", new Id("mymod", "cavern"), "ON");

// While it runs (server thread).
SettingsService settings = space.settings();
settings.set("meteors.maxActive", 40);
settings.set("environment.apply.breathing", new Id("mymod", "cavern"), "OFF");
settings.reset("meteors.maxActive");
```

A body carries its own values in the `eriniumspace:settings` component, valid on its surface and in the space it
dominates:

```json
"components": {"eriniumspace:settings": {"environment.apply.gravity": "ON", "environment.deepSpaceKelvin": 40}}
```

Only the settings [by place](CONFIGURATION.md#what-mods-set-on-top) can differ from one world or body to another;
`settings.byPlace(key)` says which. An unknown key or a value out of range is refused by the calls, and ignored with a
warning in a component.

## Environment and providers (Java)

`SpaceService.environment()` answers what a block or a point of space is like: gravity (m/s²), pressure (kPa), gas
composition, temperature (K), radiation (Sv/h) and free values of your own (`Environment.value(Id)`). `explain(...)`
says which layer said what.

A body says what it is like with the component `eriniumspace:environment` (`BodyEnvironment`), in code or in its data
pack file:

```json
"components": {"eriniumspace:environment": {
  "atmosphere": {"surface_pressure": 101.325, "scale_height": 8500, "ceiling": 40000,
                 "composition": {"mymod:oxygen": 0.21, "mymod:nitrogen": 0.79}, "surface_temperature": 288},
  "magnetic_shield": 0.99, "background_radiation": 0.0000001,
  "altitude": {"law": "eriniumspace:exponential_fade", "params": {"near": 50, "far": 150, "scale": 20}}}}
```

The answer is built by a chain of layers, lowest priority first: the body (-1000), the activity of its star (-900),
regions (-500, `RegionType.environment`), zones (-250), then the providers of mods (0 by default). Each sees what those
before it said and may change it:

```java
event.environmentProvider(new EnvironmentProvider() {
    public Id id() { return new Id("mymod", "storm"); }
    public Environment apply(ServerLevel level, BlockPos pos, Environment current) {
        double activity = current.value(SpaceWeatherService.SOLAR_ACTIVITY).orElse(0);
        return activity > 0 && current.says(Contribution.RADIATION)
                ? current.toBuilder().radiation(current.radiation() + activity).build() : current;
    }
});
```

- Say only what you mean: what nobody said reads zero and is never applied to anything (`Environment.says`).
- `apply(level, pos, …)` is for a block, `apply(pose, …)` for a point of space (craft in flight), and
  `applyToWorld(level, pos, …)` for what a whole world gets, which is what AxionEngine is told (below).
- The answer about a block is cached for `environment.sampleTicks`; call `EnvironmentService.invalidate()` when yours
  changes at once. A provider that throws is skipped and reported once.
- `environment.disabledProviders` turns off any layer, those of the engine included.

**One law at a time.** A provider replaces a result; a law replaces how the engine works one out, and is chosen per
server, world or body by a setting (`environment.laws.*`, *Settings*):

| Declared on `RegisterSpaceEvent` | Setting | The engine's |
|---|---|---|
| `temperatureLaw(id, point -> kelvins)` | `environment.laws.temperature` | day and night around the mean, damped by air |
| `sunlightLaw(id, (level, query, body) -> 0..1)` | `environment.laws.sunlight` | the hour of the world, no latitude |
| `starlightLaw(id, (query, stars) -> stars)` | `environment.laws.starlight` | the closest star alone |
| `leakLaw(id, leak -> kPa)` | `environment.laws.leak` | linear, `environment.volume.leakPerSecond` |
| `refillRule(id, refill -> kPa)` | `environment.laws.refill` | at once, free |

**Paying for the air.** A repaired sealed volume gets its pressure back at once unless a `RefillRule` is chosen: it is
then asked once per second of game for each volume that is filling (`refill.current()`, `refill.target()`,
`refill.seconds()`, the zone and its world) and answers the new pressure. Return `current` to refuse (no air in the tank,
no money), less than the target to fill slowly; it may take the air from a reserve of yours and change the data of the
zone. Pierced while filling, the volume leaks from what it had. A rule that throws fills nothing that time.

```java
event.sunlightLaw(new Id("mymod", "latitude"), (level, query, body) ->
        Math.max(0, Math.cos(query.z() / 20_000.0)) * Math.max(0, Math.sin(2 * Math.PI * (level.getDayTime() % 24_000) / 24_000.0)));
event.starlightLaw(new Id("mymod", "binary"), (query, stars) -> stars);  // every star of the system lights
event.setting("environment.laws.sunlight", Id.parse("minecraft:overworld"), "mymod:latitude");
```

## Zones (Java and data packs)

A zone is a shape anchored to something (a body, a craft, a region, a point of space or a world) that does something
to who is inside. Your type says what:

```java
event.zoneType(new ZoneType() {
    public Id id() { return new Id("mymod", "debris_field"); }
    public void onEnter(Zone zone, ServerPlayer player) { /* warn */ }
    public void onTick(Zone zone, Vessel vessel) { /* scratch the hull */ }
});
```

```java
ZoneService zones = SpaceApi.require(server).zones();
zones.create(new Id("mymod", "debris_field"), new Anchor(Ref.body(planet), Motion.fixed(0, 30_000, 0)),
        ZoneShapes.sphere(2_000), new CompoundTag());
```

The engine provides the box, the sphere and sets of cells; `RegisterSpaceEvent.zoneShape` adds yours (a
`ZoneShape.Factory` reading its JSON parameters; the example's `eriniumspace_example:shell` is what a radiation belt
is made of). The engine's type `eriniumspace:environment_override` gives its own environment to what is inside it
(`EnvironmentOverride.data(environment)` writes the data); put `"visible": true` in it to show the zone to clients and,
for a zone fixed to a world, to give it to AxionEngine. Data packs declare zones in
`data/<pack>/eriniumspace/zones/<name>.json`; the format, the `/space zone` commands and the limits are in
[CONFIGURATION.md](CONFIGURATION.md), "Zones".

Where zones overlap, `at` lists the strongest first: the highest `Zone.priority()` (`ZoneService.setPriority`, or the
`priority` field of a data pack), then the smallest. A data pack zone is changed and removed like any other; the change
is saved and wins over the file until `ZoneService.restore`.

A zone type may also shape the conditions inside its zones: `changesEnvironment()` true, then `environment(zone, level,
pos, current)` for a block and `environment(zone, pose, current)` for a point of space return the conditions there. As
for region types, only what differs from `current` is said. Zones are applied from the weakest to the strongest, the
override zones among them, after the body and the regions and before the providers of mods; a disabled layer
`eriniumspace:zone` turns them all off.

```java
public boolean changesEnvironment() { return true; }
public Environment environment(Zone zone, ServerLevel level, BlockPos pos, Environment current) {
    return current.toBuilder().gravity(current.gravity() * 0.5).value(new Id("mymod", "dust"), 4).build();
}
```

For AxionEngine, a zone of this kind fixed to a world is given to it like an override zone (`"visible": true` in its
data, or `environment.axion.hiddenZones`), with what it changes at its centre: a zone given to AxionEngine holds one
value everywhere.

A zone type sees players and craft. One that also wants other entities says so: `tracksEntities()` true, then
`tracks(zone, entity)` picks them, and `onEntityEnter`, `onEntityTick`, `onEntityLeave` and the zone events (kind
`ENTITY`) follow them. Every loaded entity of every world is then looked at on each sample: ask only if you need it.

## Sealed volumes (Java)

```java
VolumeService volumes = SpaceApi.require(server).volumes();
Volume found = volumes.detect(level, pos);                 // sealed(), blocks(), leaks()
Zone room = volumes.pressurize(level, pos, Environment.builder().pressure(101.3)
        .gas(new Id("mymod", "oxygen"), 0.21).temperature(293).build());
volumes.leaking(room);                                     // and VolumeEvent: SEALED, LEAKING, RESTORED
volumes.recheck(room);                                     // now; or recheck(level, pos) after a change of yours
volumes.release(room);
```

The engine walks the blocks through the faces that let air through; `RegisterSpaceEvent.airtightRule` says what your
blocks do. It never charges for air: a mod that wants it paid for releases a `LEAKING` volume and pressurizes it again.
When it is checked, how it leaks and what it cannot see are in [CONFIGURATION.md](CONFIGURATION.md), "Sealed volumes".

## Applying environment to entities (Java)

The engine applies gravity and the lack of air itself; for cold, heat, vacuum and radiation it only says who is exposed,
and a mod decides what that does (when and where it applies is in [CONFIGURATION.md](CONFIGURATION.md)).

```java
@SubscribeEvent
public static void register(RegisterSpaceEvent event) {
    event.breathableGas(new Id("mymod", "oxygen"));
    event.environmentProtection(new EnvironmentProtection() {
        public Id id() { return new Id("mymod", "suit"); }
        public double factor(Entity entity, Hazard hazard) { return wearsMySuit(entity) ? 0.1 : 1; }
    });
    event.environmentRule(new EnvironmentRule() {
        public Id id() { return new Id("mymod", "burns"); }
        public void apply(Subject subject, Environment here, Exposure exposure) {
            // exposure.hazard(), exposure.value(), exposure.dose(), exposure.seconds()
        }
    });
}
```

- A **subject** is a player, a vehicle, or a creature you expose: an entity type tagged `eriniumspace:exposed`, or one
  `RegisterSpaceEvent.exposedEntities(id, creature -> ...)` picks. It then has its dose, its event and the rules like a
  player (`subject.entity()`), and its dose goes with it when it dies. Exposure is computed every `environment.sampleTicks`. A creative or
  spectator player is not exposed.
- `value` is sieverts per hour for radiation, the kelvins beyond the threshold for cold and heat, the kilopascals short
  of the threshold for vacuum, after protections (multiplied together: under 1 they shield, over 1 they make it worse, a
  negative one counts as 0). The thresholds can be set for one world or one body (*Settings*). `seconds` is the time since
  the previous sample: multiply by it, the interval is a setting and grows on a crowded server.
- **Your own hazards**: the engine reads four (`Hazard.RADIATION`, `COLD`, `HEAT`, `VACUUM`);
  `RegisterSpaceEvent.hazard(new Hazard(new Id("mymod", "spores")), (subject, here) -> ...)` adds yours. It is asked for
  every subject at every sample, protections apply, then the event and the rules; no dose is counted. A rule or a
  protection that only knows the engine's four should ignore the others (`hazard.equals(...)`).
- `factor(Entity, Hazard)` is asked for players. A vehicle is not an entity: override `factor(Subject, Hazard)` to
  shield it.
- `EnvironmentExposureEvent` (Forge bus, cancelable) is posted before the rules; cancelled, no dose is counted.
- `EnvironmentService.dose(subject)` and `setDose` read and change the accumulated radiation, for a medicine say.
- Entity type tags: `eriniumspace:does_not_breathe`, `eriniumspace:needs_air` (undead that need it all the same) and
  `eriniumspace:keeps_its_gravity` (what a mod drives itself).
- **What else falls**: tag an entity type `eriniumspace:falls` (it loses 0.04 block/tick² as items, boats and minecarts
  do), or `RegisterSpaceEvent.fallingEntities(id, pull)` with what your entity takes from its own vertical speed each
  tick. The designation is asked on the server and on clients. A boat driven by a player is computed by that player's
  client, which the server only tells the share.
- **Who breathes what** is a `BreathRule` (`RegisterSpaceEvent.breathRule`): for one creature and the environment at its
  eyes it says whether it needs air, which gases it breathes and the partial pressure it needs. Rules chain in the order
  they were declared, from the engine's default:

  ```java
  event.breathRule(new BreathRule() {
      public Id id() { return new Id("mymod", "martians"); }
      public Respiration breath(LivingEntity entity, Environment here, Respiration usual) {
          return entity instanceof Martian ? usual.withGases(Set.of(METHANE)).withMinimumKpa(2) : usual;
      }
  });
  ```
- Breathing is Forge's `LivingBreatheEvent`: the engine refuses the air at high priority; a suit of yours gives it back
  after it (the example does so for its helmet, at low priority).

## Providing the environment to AxionEngine

Craft of AxionEngine do not ask the engine: the engine pushes what its chain says to AxionEngine, every
`environment.sampleTicks`. A craft of yours reads it as any AxionEngine craft does (`VehicleView.environment()`, the
skiff of the example slows down in the nebula that way). What reaches craft:

- **a whole world**: one gravity and one exponential of air, from the body of a surface, the middle of a flight world,
  or your provider's `applyToWorld` (never its `apply`: what is said of one block is not given to a world);
- **zones** of type `eriniumspace:environment_override` fixed to a world and visible (spheres and boxes; at most 64 per
  world, `environment.axion.maxZones`);
- **near a body in a flight world**, a radial pull, computed from the chain at each craft (a force: a vehicle
  controller still reads a zero gravity there);
- **inside an atmosphere in a flight world**, the air of the body at the altitude of the craft, so that it brakes there
  as on the surface;
- wind, gusts, rain and wet ground, from the free values of `SpaceWeatherService`.

**Everything the engine says, to every craft** (`environment.axion.localGravity`, off by default, settable per world or
body): each AxionEngine craft then gets the gravity of the place where it is, regions, zones attached to a craft or to a
point of space, hidden or cell zones, zones over the limit and altitude laws included. A craft does not feel the zones it
carries itself. It is a force the engine pushes, so a vehicle controller still reads AxionEngine's own gravity, and it
wins over the AxionEngine zones of other mods at that place.

The details and settings are in [CONFIGURATION.md](CONFIGURATION.md), "What AxionEngine is told".

### Deciding the pull of one craft

The pull towards a body (`environment.axion.radialGravity`, on by default) can be decided craft by craft, without
touching other mods' craft or the weight of players:

```java
event.radialGravityRule(new RadialGravityRule() {
    public Id id() { return new Id("mymod", "hover"); }
    public double factor(Vessel vessel, Body around) {
        // 0: this craft hovers; 0.5: half the pull; 1: unchanged (always say 1 for craft that are not yours).
        return vessel.data().getBoolean("mymod:hovering") ? 0 : 1;
    }
});
```

The factors of all rules multiply. It is asked every `environment.axion.radialSampleTicks` (5 by default); a negative
factor counts as 0, a number that is not finite or an exception as 1. It only scales the pull the engine would give. Craft
docked or towed together share their pulls: a rule that holds one should hold the others too. On the surface of a
planet, gravity is the world's (AxionEngine): a vehicle controller of yours counters it there.

### Deciding the brake of one craft

The air of a body brakes a craft in flight below its ceiling (`environment.axion.atmosphereDrag`, on by default). A
mod scales that brake craft by craft:

```java
event.atmosphereDragRule(new AtmosphereDragRule() {
    public Id id() { return new Id("mymod", "parachute"); }
    public double factor(Vessel vessel, Body around) {
        // 0: no brake; 1: the drag of its file (always say 1 for craft that are not yours); 8: an open parachute.
        return vessel.data().getBoolean("mymod:chute") ? 8 : 1;
    }
});
```

The factors of all rules multiply. It is asked every `environment.sampleTicks` (10 by default) for each craft in flight
inside an air; a negative factor counts as 0, a number that is not finite or an exception as 1. It only scales drag: it
makes no air above the atmosphere, leaves lift as the air gives it, and does nothing on a surface. A lifting surface's
drag is capped at 4 times by AxionEngine. The craft needs an `aero` block to have any drag at all.

A vehicle controller of yours that reads the air (`view.environment()`) now finds the planet's air in flight too. If it
computes a drag of its own, check that the craft can still climb out: the factor above does not reach it. The skiff of
the example caps its own at 10 m/s², below its thrust.

### Deciding whose path is loaded ahead

A craft that no player drives does not wait for the chunks ahead of it: when one is not ready, it enters it, leaves the
world until the chunk is ready, and comes back with its speed. The engine asks AxionEngine to load the path of such
craft in flight (`flight.trajectoryLoading`): they wait at the edge instead, and go on with all their speed. A mod
decides craft by craft:

```java
event.trajectoryLoadingRule(new TrajectoryLoadingRule() {
    public Id id() { return new Id("mymod", "autopilot"); }
    public boolean loads(Vessel vessel, boolean wanted) {
        // wanted: what the setting and the rules before this one say. Return it for craft that are not yours.
        return vessel.data().getBoolean("mymod:autopilot") || wanted;
    }
});
```

The rules follow one another in the order they are declared and the last one decides; one that throws is ignored. It is
asked every tick for each craft in flight that the engine does not hold still, and a new answer acts on that tick. A
craft loaded this way also stays simulated far from any player. For a drone that flies on alone, its type must say so
too (`VesselType.holdWhenUnattended`), or the engine holds it still and loads nothing.

Outside a flight zone, or with your own timing, ask the body yourself: `PilotableBody.loadAhead(ticks)`, renewed before
it ends, and `stopLoadingAhead()`. A `PilotableBody` of yours gets the same calls from the engine; both do nothing by
default. Answer `true` to `loadsOwnPath()` if whatever simulates your body already loads its path.

## What a player's client knows

The server decides. Each player receives, then only the differences of, the star systems, bodies, vehicles, free
objects, regions, events and viewpoint it may see. On the client, `SpaceClientApi.get()` gives this `ClientSpace`:
poses are computed there at the estimated server time, `listen` is told when something changed, and
`requestDestinations` / `requestTravel` are checked again by the server.

**What is around the player** (a helmet display): `watchEnvironment()` asks the server for it, and returns how to stop;
`localEnvironment()` then gives gravity, pressure, composition, temperature, radiation, the accumulated dose and mods'
values where the player is, at the server's sample rate, sent when they change (`NaN`: nothing says it). Nothing is sent
while no mod watches. The engine draws nothing.

What is sent is decided on the server:

- `visibleTo` of the vehicle, object, region and event types, and of every registered `VisibilityFilter` for systems,
  bodies, components, vehicle fields, and any vehicle, object, region or zone (`thing`) or its points (`thingField`). A rule
  that throws hides. Hiding a body hides what moves around it and what is anchored to it, and the state of a vehicle that is
  there or going there.
- `clientData` of the types: the only data of yours a client gets. `data()` stays on the server.
- `RegionType.mirrored()`: `RegionView.miniature()` gives the rough shape of the blocks, refreshed as the game saves
  chunks. `miniatureCubes(region)` says how many cubes it may hold (2 000), `miniatureCubeSize(region)` how fine they
  may be (4 blocks; 1 is block by block). The first byte of the miniature is the power of two of a cube's side, then
  come three big-endian `short` per cube, its position in cubes from the centre of the first box.

Nothing sent has a size limit of ours: what does not fit in one packet travels in parts and is put together again before
your code sees it (client data of any size, any number of destinations, a miniature of any size, the data of a veil or
of a meteor). It still costs what it weighs, on each sync that changes it.

Things whose mod is missing are not sent. `DestinationType.anchor` and `TrajectoryPlanner.position` also run on the
client, to place what it sees: keep them free of server-only state.

A passage between worlds is hidden only if asked for: declare a `PassageVeil` in `RegisterSpaceClientEvent` (mod bus,
client only) and name it in `TransitRequest.effect`. The engine asks for `eriniumspace:atmosphere` when entering or
leaving an atmosphere.

Your veil also says how long the client waits (`PassageVeil.giveUpSeconds`, `terrainTimeoutSeconds`,
`hardLimitSeconds`, `settleSeconds`), and the server's waits are the settings `transit.timeoutSeconds`,
`vessels.passageTimeoutSeconds` and `vessels.passageRetryTicks`: raise both sides for a slow world generation.

**Sounds and pressure.** `RegisterSpaceClientEvent.vacuumSound(rule)` adds a `VacuumSoundRule` over the engine's (which
follows the client setting `environment.client.vacuumSound`): it is asked for every sound that starts, with the pressure
around the player, and decides whether it is heard.

A passage with a player waits `transit.playerMinimumTicks` (44) before it moves anyone, the time a veil takes to cover
the screen; `TransitRequest.minimumTicks(n)` asks for more, or for less (the player then sees the change of world: your
call).

**Who may go where.** `VesselType.mayTravel(player, vessel, destination)` and the cancelable `TravelPermissionEvent`
refuse any destination to a player, the engine's own included (orbit, surface, vessel, object, region);
`DestinationType.allowed` does it for your own places. Operators are not asked (see "Who is protected, and against what"). **How long it takes** is the
`TrajectoryPlanner`'s: `minimumDuration(vessel)` goes under the server's `travel.minimumSeconds` (zero for a jump), and
`VesselDepartEvent.setDuration` is not bound by either.

## Space weather: storms, wind and rain (Java)

`SpaceService.weather()`:

- `solarActivity(star)`: 0 is calm, 1 the strongest storm of the built-in laws; a law or a storm of yours may go past it,
  and the radiation follows (`1 + activity × weather.solar.radiationGain`). Its law is a setting (`docs/CONFIGURATION.md`, "Space and planetary weather"); yours
  is declared by `RegisterSpaceEvent.solarLaw(id, (star, universeSeconds, seed) -> …)` and must be a pure function of its
  arguments and of what your mod saves. It is asked at most once per universe second and star.
- `boost(star, amount, seconds)`: a storm that ends by itself and survives a restart. Storms do not add up: the strongest
  running one counts. Give it a name, `boost(star, new Id("mymod", "flare"), amount, seconds)`, to set it again or call it
  off alone (`cancelBoost(star, name)`); `calm(star)` calls every storm off and `boosts(star)` lists them.
- `EventConditions.solarActivityAtLeast(star, value)` for the events that only happen during a storm. To act on those
  exposed to a storm, use an `EnvironmentRule`: the radiation is already raised, and
  `here.value(SpaceWeatherService.SOLAR_ACTIVITY)` says the activity.
- `weatherAt(level)`: the rain and thunder of the world, and the free values the engine says at its spawn point.

**Wind, rain, wet ground.** Declare them as free values from your environment provider, zone or region:

```java
return current.toBuilder().value(SpaceWeatherService.WIND_X, 12).value(SpaceWeatherService.RAIN, 0.5).build();
```

A provider that wants them for a whole world also writes `EnvironmentProvider.applyToWorld`: what it says of one block is never
given to a whole world. AxionEngine gets them for its craft; anything else (particles, sound, damage) is the mod's.

## Meteors (Java)

The engine makes no meteor fall by itself and ships no look for one. `SpaceService.meteors()`:

```java
MeteorSpec spec = MeteorSpec.builder(Id.parse("yourmod:iron"), new Vec3d(x, 400, z), new Vec3d(30, -60, 0),
                800 /* kg */, 1.2 /* blocks */)
        .block("yourmod:meteor_rock")          // what is seen flying; none: nothing is drawn
        .particle("minecraft:large_smoke", 6)  // its trail for the players nearby
        .resource("minecraft:iron_ore", 12)    // what the built-in crater leaves at its bottom
        .data(myTag)                           // yours, any size, sent to the clients with the announcement
        .build();
Meteor meteor = SpaceApi.require(server).meteors().spawn(level, spec);
```

`spawn` throws `IllegalArgumentException` for what cannot be read (block, particle, law, speed past
`meteors.maxSpeed`, data too heavy) and `SpaceRefusedException` for `LIMIT_REACHED`, `UNREACHABLE` (below the build
limit in a chunk that is not loaded, for a meteor that would be lost there, or a closed world) and `CANCELLED` (a
`MeteorSpawnEvent` listener). A meteor is not
saved: it does not survive a restart, and unloading its world cancels it. Everything runs on the server thread.

**Your own quota.** `meteors.maxActive` is shared by everyone; `RegisterSpaceEvent.meteorQuota(namespace, max)` gives
the meteors whose kind is in your namespace a count of their own. A server with `meteors.maxActive` at 0 still has no
meteor at all, and `meteors.maxPerChunkRadius` holds for everyone.

**Your own behaviour.** Declare on `RegisterSpaceEvent`, then name it in the spec:

- `meteorTrajectory(id, moment -> new MeteorStep(position, velocity, mass))`: where the meteor is after each tick.
  `MeteorMoment` gives the environment, the gravity and air density there, and your `data`. The engine still stops it on
  blocks, and on vessels and entities if asked to. The built-in one is `MeteorSpec.BALLISTIC` (parabola, drag, ablation).
- `meteorCrater(id, impact -> Optional.of(new MeteorCrater(blueprint, origin)))`: what the impact changes, as a
  `Blueprint` (air included where you dig). `MeteorSpec.BOWL` is the built-in crater, `MeteorSpec.NO_CRATER` none. The
  engine filters any law's plan: protected blocks, unbreakable blocks and (unless `meteors.destroyBlockEntities`) blocks
  holding data are left alone, and counted in `refusedCells()`. A crater that must pass over one of these says so:
  `new MeteorCrater(plan, origin, Set.of(MeteorCrater.Protection.REGIONS))`, `UNBREAKABLE` or `BLOCK_ENTITIES`.

**Steering.** `Meteor.setVelocity`, `setPosition` and `setMass` change a meteor in flight, from a listener or from any
code on the server thread. A meteor turned while it meets a vessel or an entity (without stopping on it) leaves from
that point.

**Chunks that are not loaded.** By default a meteor that reaches one is lost. `.unloadedChunks(WAIT)` makes it stop
there until the chunk is loaded; `LOAD` makes it load what it flies through and what its crater covers, for as long as
it needs it, and lets it start anywhere. `meteors.unloadedChunks` is the server's choice for meteors that ask nothing.

**Events** (Forge bus, server):

| Event | When | What you can do |
|---|---|---|
| `MeteorSpawnEvent` | before it exists | cancel |
| `MeteorImpactEvent` | it hits a block, before anything changes | cancel, or replace the crater with `setCrater` |
| `MeteorVehicleHitEvent` | it meets a vessel: its shape (`PhysicalProfile`), or `meteors.craftHitRadius` around its place | cancel (it flies on, nothing is hurt), `setImpulse`, `setDamagePoints` (0: nothing is hurt), `setConsumed(false)` |
| `MeteorEntityHitEvent` | it meets a player, a creature or another entity (spectators aside), once each | `setConsumed(true)` to stop it there (the default is `meteors.stopAtEntities`), do your own damage, turn it |
| `MeteorEndEvent` | its flight is over (`IMPACTED`, `BURNED`, `ABANDONED`, `CANCELLED`) | read `craterJob()` |
| `MeteorCraterEvent` | its crater starts waiting, waits for another reason, or is given up | read `problem()`, call `meteor.cancel()` to give it up |

The crater is a construction job: `meteor.craterJob()` gives its progress, and `cancel()` puts back what it had written.
While the engine cannot place it (another construction holds the place, the world is not there, a limit is reached…)
it retries for `meteors.craterRetrySeconds`, and `meteor.craterProblem()` says why: `reason()` is one of the
`SpaceRefusedException` reasons (`BUSY`, `UNREACHABLE`, `CANCELLED`…) or `CraterProblem.FAILED`, `message()` is
translatable (`Notices.component`), `abandoned()` is true once given up (`meteor.craterFailure()` then holds the English
text). `MeteorService.awaitingCrater()` lists the meteors still waiting; `/space meteor list` shows them.

**Vessels.** A meteor and a vessel meet along the way both made during the tick, so neither is too fast to be hit, and the
nearest thing on the way of the meteor is hit first. The vessel gets `PilotableBody.applyImpulse(impulse, at)` (N·s, at a place
of the world), then loses points: half the mass of the meteor times the square of its speed **seen from the vessel**
(`event.energy()`, in joules), turned into points by `damage.pointsPerMegajoule` (`event.damagePoints()`). That is an
ordinary hit of kind `DamageRequest.METEOR`: your `DamageRule`s and `SpaceDamageEvent` see it. `meteors.craftDamage` turns it
off. A vessel without points loses none, but its craft takes the impact if it can. Both methods of the body do nothing unless you implement them for your own bodies.
AxionEngine craft have them when the loaded AxionEngine can; AxionEngine ignores a push on a craft it does not simulate
(suspended far from every player). A meteor that hits blocks of a declared region (a station) hurts that region in the same way.

**Drawing them from far.** Each player of the meteor's world is told where it is (unless `.announced(false)` or
`meteors.announce = false`): on the client, `ClientSpace.meteors()` returns `MeteorView`s (kind, dimension, position,
velocity, game tick, radius, your data); `positionAt(level.getGameTime())` extrapolates between two updates.
`ClientSpace.listen` tells you when one appears or goes.

**From a space event.** A `SpaceEventType` of yours spawns meteors in `onTick`, `onEnd` or a `SpaceEventStartEvent` listener; a `Scenario` chains
such events.

## Altitude: the stretched climb and the sky

A body turns the height in its world into an altitude with a law, declared in its `eriniumspace:environment` component:
the engine's `eriniumspace:exponential_fade` `{near, far, scale}` (one metre per block up to `near` blocks above
`zero_y`, then more, up to `scale` metres per block from `far`), or your own (`RegisterSpaceEvent.altitudeLaw`, called
on the server and on the client). Everything that speaks of altitude follows it: gravity, air pressure, and:

- **craft**: a craft on the surface of such a body is told its own distance scale, so a climb of a few hundred blocks
  is a climb of kilometres (settings `environment.altitude.*`). A body of your own gets `PilotableBody.stretch` and
  `unstretch`; to keep a craft of yours at one metre per block, stretch it to 1 under a cause of your own.
- **the sky**: on the client, `ClientSpace.localAltitude()` gives, where the player is on such a surface, the body, the
  Y of altitude zero and the law: `metres(cameraY)` is the altitude to darken the sky by, and the body gives the radius
  for the curve of the horizon. The engine draws nothing; the example does.

Declaring the component on a body also turns on, in `AUTO` mode, the effects of what that body says (see
`docs/CONFIGURATION.md`), and of that body only: a body with a law but no `atmosphere` is a vacuum.

## The sky seen from the ground

The engine draws no sky. It says how much of it can be seen: on the client, `ClientSpace.localSky()` gives, where the
player is on the surface of a body that declares `eriniumspace:environment`, the height of the star above the horizon,
the air pressure at the player's height, the rain, and two numbers from 0 to 1 to draw with: `worldVisibility()` for
planets and moons, `objectVisibility()` for everything else (client settings `environment.client.sky.*`). Empty
elsewhere: draw everything.

The numbers come from a law, the engine's `eriniumspace:daylight` unless the body names another one:

```json
"sky": { "law": "eriniumspace:daylight", "params": { "night_degrees": -12, "day_degrees": 6, "reference_pressure": 101.325 } }
```

The air hides what it lights: under `reference_pressure` kPa at noon only the floor remains, at night (the star
`night_degrees` under the horizon or lower) and without air everything is visible, and rain hides the sky as far as
there is air. A law of your own is declared with `RegisterSpaceEvent.skyVisibility` (a `SkyVisibilityType`, called on
the client): `visibility(starElevation, pressureKpa, rain, floor)`, or, to know more, override
`visibility(SkyConditions)`, which adds the body, the altitude, the time of day, the universe time and the universe (every
body and where it is: an eclipse, a second sun). A law that throws hides nothing.

What the example does with it (`client/SurfaceSky`), and what a mod replacing the sun of a world has to know:

- The light of a world follows `Level.getTimeOfDay`. Draw the star from that number, where the game draws its sun, or
  the light and the picture will disagree. The example turns the whole sky of a surface with it. A day of its own for
  each planet is only what the world's clock gives (see "The day, the weather and the seed of a world").
- `DimensionSpecialEffects` are registered by name, for every world using that name: the example registers
  `minecraft:overworld` and gives the sky of the game back where it knows no body. Another mod registering the same
  name, or a shader pack, can take the sky over.

## Vehicle bodies and crews (Java)

A `VesselType` names the AxionEngine definition of its body (`definition`), or a mod gives the body itself with a
`VesselBodyProvider`. `PilotableBody` may be implemented by mods: methods added to it later come with defaults.
`VesselService.retype` changes the type of a living vehicle and keeps the rest.

- **A state of your own** (under repair, captured, in a hangar the engine knows nothing of):
  `vessels().enter(id, new VesselState.Custom(Id.parse("mymod:captured"), anchor, params, version))`, or
  `VesselRequest.state(...)` to create a vehicle in it. The engine saves it, sends it to clients (`params` are visible to
  them) and treats the vehicle as one that is `Free`: it follows `anchor`, and the engine never takes it out by itself.
  `park`, `release`, `travel` or a surface do; veto the vehicle events to keep others from doing so.

- **Which provider is asked first** is `VesselBodyProvider.priority()`: the highest first; the engine's (AxionEngine) is
  0 and comes after the mods of the same priority, so a negative one only serves where the engine does nothing.
- **Completing a body that is not yours**, the engine's included: `RegisterSpaceEvent.pilotableBodyDecorator` returns a
  `ForwardingPilotableBody` with what you change (`grounded`, `energy`, `canChangeWorld`…). The engine still knows the
  AxionEngine craft underneath.

- **A body is attached** (created, found again, or replaced by `VesselService.repair`): `VesselBodyAttachedEvent` and
  `VesselType.bodyAttached`, once the body is ready. That is where a mod gives fuel (`setEnergy`, `fillEnergy`), cargo or
  controllers back.
- **A lasting body that cannot be found is not destroyed**: `Vessel.bodyMissing`, `VesselBodyMissingEvent`. The vehicle
  takes it back if it shows up; `repair` asks for a new one, and the old one, if it ever returns, is frozen
  (`eriniumspace:replaced`), never removed.
- **A wreck** is a vehicle that was explicitly lost: its body destroyed (AxionEngine says so; your provider calls
  `VesselService.bodyDestroyed(vehicle, key)` for its own, see below), `VesselService.wreck` called by a mod, or vital components
  at zero (see "Points, hits, destruction and debris"). It keeps nobody aboard and does not depart; your mod may still move it
  with `drive`, to make it drift or tow it, unless it was lost in a world (`Landed`, `Flying`): it then stays where it is, and
  `drive` answers `BUSY`.
  Wrecked on its way, its trip ends there: it drifts from where it was, and there is no `VesselArriveEvent`.
- **The craft of a wreck** stays in its world with its blocks and its cargo, unless it was destroyed: the engine neither holds nor
  flies it any more, anybody may sit in it, and it does not follow a docked vehicle into another world. The wreck only remembers
  it (`Vessel.bodyKey`). `repair` takes it back, at once if it is loaded and when its chunks are otherwise: the vehicle is then
  where its craft is, even if somebody moved it, and whoever is seated joins the crew if they may, and is put down if not. A new
  body is made only if none is left: destroyed, taken by another vehicle, not a lasting one, not found where it was last seen once
  that place has been loaded for `vessels.bodySearchTicks`, or in a world, or from a body provider, that is no longer there. A
  repair that waits for its craft still does after a restart.
- **Gone, or not there yet?** A world made through `DimensionService` and closed will open again, and the engine's own provider
  waits for AxionEngine: both are waited for, however long it takes. Any other world that is not open, and any provider that no
  mod has declared, count as gone if they are still not there after `vessels.bodySearchTicks`. If your mod opens its worlds after
  the server has started, that is the time it has; what it then opens too late is not lost, its craft is only frozen
  (`eriniumspace:replaced`). `repair` does this for a healthy vehicle too. A vehicle that is itself landed, or flying, in the
  world that is gone has nowhere to get a body: put it elsewhere with `land` or `fly`, it gets one there. Until its old body counts
  as gone, both refuse (`UNREACHABLE`).
- **A craft that is nobody's.** Removing a wreck leaves its craft in the world. The engine then remembers where it is, across
  restarts, and puts no vehicle there in the flight zone. It is free, and so is a craft whose vehicle has no record any more:
  worlds copied without the data of the engine are not frozen. The engine freezes a craft, and never removes it, in two cases: a
  new body has replaced it (`eriniumspace:replaced`), or it is not sure whose it is (`eriniumspace:duplicate`), because its vehicle
  has another one, because another copy has the same key, or because something of the save cannot be read (the record of a vehicle,
  or a damaged file set aside) and its vehicle may be in it. The engine removes a craft in a single case: the record of a healthy
  vehicle was removed, and its craft goes with it, unless another vehicle has it. One that is not loaded then goes when it comes
  back, in the world where it was last seen: in any other world it is a second copy, frozen and listed.
  - `VesselService.leftBodies()` lists them: key, place, what holds them, whether they are loaded. `freeBody(key, world)` frees
    one for good, loaded or not: it stays free once it has reloaded, and after a restart. `forgetBody(key, world)` is for one that
    vanished without being destroyed (region files deleted by hand): the engine may use its place again. It refuses one that is
    loaded. Nothing tells a craft that vanished from one that is only unloaded; an AxionEngine craft forgotten by mistake is noted
    again when it reloads, if it carries the name of a vehicle, and freed if it does not (one a provider had given to a vehicle).
    Once forgotten, the second copy of the craft of a healthy vehicle may become its body, if it reloads while the vehicle's own is
    not loaded: the other one is then frozen when it comes back, and nothing is lost. A body given to a vehicle by a provider leaves
    the list, and nothing of this holds it any more.
  - **The same craft in two worlds.** After a hard stop a craft may be in a world other than the one the engine knows: a stale copy,
    or the real one, which had just changed world. Nothing tells which, so the one that is not where it is known to be is frozen,
    and changes nothing to what the engine knows. Look, then free it: if the known one is not loaded in its world, a wreck (or a
    repair that waits) now takes back the one you freed. The old place stays in the list, free, until `forgetBody`. If both are
    there, both stay, each with its cargo. A vehicle that waits for its craft, and has not found it where it was last seen once that
    place has been loaded for `vessels.bodySearchTicks`, takes the other one by itself if it is loaded.
  - **The bodies of your mod.** One whose vehicle has no record any more is not followed once it is unloaded, nor after a restart:
    its place is the last one known, and forgotten by mistake it is not noted again. Your provider says what the engine cannot see:
    `loaded(key, level)`, `true` while that body is there, which `LeftBody.loaded` repeats and which keeps it from being forgotten.
    And your provider freezes it, since `replaced` asked it to: `freed(key, world)` tells it to stop, now or when that body comes
    back. The engine does not remember which provider made a body: both go to every provider of a mod, for every craft of the list,
    those of AxionEngine included. For a key you do not know, do nothing and answer `false`. By default that is what they do.
- **The body of your mod is destroyed**: call `bodyDestroyed` with the vehicle it was made for and the key it gave
  (`VesselBody.key`, `null` if it has none). If it is still the body of that vehicle, or the one its wreck left, the vehicle is a
  wreck with nothing to take back. If another vehicle has taken it, or the record is gone, no vehicle changes and it answers
  `false`; the engine only forgets the place it had. A body without a key that another vehicle has taken does not give back the
  place the engine keeps for the first one: nothing ties the two together (`forgetBody` with the id of the first vehicle does, once
  that body is not loaded).
  ```java
  space.vessels().bodyDestroyed(craft.madeFor, craft.key().orElse(null));
  ```
- **Seats and roles**: a driver seat gives `CrewMember.PILOT` and, for a player, asks for `mayCommand`; other seats give
  `CrewMember.PASSENGER`. `VesselType.role` changes that, per seat. A role of your own, given with `board`, is kept when
  the player moves between seats or rejoins. `VesselSeatEvent.Enter`, `.Entered` and `.Leave` report the seats;
  `VesselLeaveEvent` is only published when somebody actually leaves the crew.
- **Coupling**: `dock` and `undock` take the acting player, both are cancelable (`VesselDockEvent`,
  `VesselUndockEvent`), and `BodyLink` can describe another vehicle, a loose body (winch load, crate) or a block anchor.
  - `VesselService.dock(vessel, socket, other, otherSocket)` answers a `DockResult`, never throws for a missing body:
    `NO_BODY` (no body, a wreck, or AxionEngine absent or off), `UNREACHABLE` (the same vessel, two worlds, farther
    than `vessels.dockReach`), `REFUSED` (a mod cancelled the event, a vessel is between two worlds, or AxionEngine said
    CYCLE, CHAIN, NOT_ANCHORABLE, MAGNET_OFF or anything else), then `UNKNOWN_SOCKET`, `INCOMPATIBLE`, `SOCKET_BUSY`,
    `DOCKED`. The mods are asked only for a dock that could happen: for an AxionEngine body, `VesselDockEvent` is posted
    when AxionEngine has judged the attach possible (sockets known, compatible and free, no cycle, chain short enough,
    magnet on), so an `UNKNOWN_SOCKET`, `INCOMPATIBLE`, `SOCKET_BUSY`, `CYCLE`, `CHAIN` or `MAGNET_OFF` never reaches
    them; a mod body has no such hook, so the event comes before the request to its body, which may still refuse.
    `vessels.dockReach` is measured between the origins of the two bodies (not their sockets) and applies to this call
    only, not to an attach made by a gesture or straight through AxionEngine. The form that takes a `ServerPlayer` checks
    `mayCommand` on **both** vessels and throws `SpaceRefusedException(NOT_ALLOWED)`; `undock(player, ...)` checks the
    vessel it names. A player's request is never taken from a packet: the engine has none for docking, so a mod that
    adds one must go through these forms.
  - A mod body docks with the engine body through `PilotableBody.dock(socket, other, otherSocket)`: the other body is
    found by its `key()` (the AxionEngine assembly id). A mod body's `links()` may name only `otherBody`: the service
    fills `otherVessel` in from the fleet (`VesselService.links`).
  - What AxionEngine does by itself is told, once per vessel and a tick later, never for what `dock` or `undock` did:
    `VesselLinkEvent.Broken` (with `cause()`: `detached` for a player's gesture or another mod, `broken` past its force,
    `misaligned`, `magnet_off`, `removed` when the other end is gone, `teleported` when a block anchor was let go because
    the craft was moved) and `VesselLinkEvent.Restored` (a dock found again after a reload or restart, read back every
    `vessels.linkWatchTicks` ticks until AxionEngine says it, demand D6; both vessels are told, and so are both when a
    failed passage makes the link again). A mod may undock from its `Restored` listener. A body whose `links()` throws
    at a reading is skipped, not taken for undocked.
  - Gestures are judged too: a player who does not command a vessel cannot attach or detach its assembly by clicking
    (the refusal is the translation key `eriniumspace.dock.not_allowed`, to translate in your mod), and an attach
    between two vessels of the engine asks `VesselDockEvent` (`by` is the player, empty for another mod). A detach by
    gesture is not offered to `VesselUndockEvent` (D6).
  - **Docked vessels move as one.** Moving one (`moveTo`, recentring, `land`, `fly`, take-off, atmosphere exit and
    entry, voyages) takes everything tied to it, directly or through others: same relative places, same crews on their
    seats, whoever stands on any of them, and, for a change of world, the links undone and made again on the other side.
    A vehicle's loose loads (winch load, crate) come too, changing world with it (`VesselTowLoadEvent`, per load:
    `setFollows(false)` leaves it, cancel stops the move). The vehicle you move decides where; the others get the state
    that goes with its own (flying beside it, landed beside it, travelling with it), and `VesselPlaceEvent` is posted
    for each.
  - **What follows is yours to choose.** `VesselTowEvent` is posted for each docked vehicle before anything is touched:
    `setFollows(false)` leaves that one (and what only it holds) behind, its link to the set undone with
    `VesselUndockEvent`; cancel the event to stop the whole move. The server setting `vessels.dockedMoveTogether = false`
    makes "behind" the default. Cancel the `VesselUndockEvent` of a link that must be undone and nothing moves.
  - The whole set passes or none does: if one body cannot change world (`canChangeWorld`, or a `changeWorld` that fails),
    all stay, or come back, and are tied again (`VesselLinkEvent.Restored`). After a stop in the middle, the set is
    brought together where the first of them arrived, then tied again.
- **Energy**: `PilotableBody.energy()` lists the stores the body declares (name, carrier, amount, capacity); empty for a
  body without any. `setEnergy(store, amount)` and `fillEnergy(store, carrier, amount)` act on one. `/space energy
  <vessel>` reads them.
- **Administration**: `/space dock <vessel> <socket> <other> <otherSocket>`, `/space undock <vessel> <socket>`,
  `/space links <vessel>`, `/space energy <vessel>`; operators, or the `eriniumspace.command.<name>` permission. The craft that
  are nobody's: `/space craft list [page]`, `/space craft free <key> [world]`, `/space craft forget <key> [world]`; `all` instead of
  the key for every one of them (`forget all` keeps those that are loaded, and forgets those that are only unloaded too: their
  places in the flight zone may then be given to others until they reload). Permission level 3, or `eriniumspace.command.craft`.

## Flight

A vessel flies in the flight zone of its star system (format in `CONFIGURATION.md`): a `Flying` state says around which
reference it is, at which offset in metres, its orientation and velocity, and where its body is in the zone. The engine
reads the path its body makes there, multiplied by `PilotableBody.distanceFactor`, and moves it in space by that much.

- **Zones from code.** `RegisterSpaceEvent.flightZone` / `cellSpace`, and `SpaceService.layouts()` during play
  (`putFlightZone`, `removeFlightZone`, `resetFlightZone`, the same for parcel spaces).
- **Who shares a cell is replaceable.** `RegisterSpaceEvent.flightArrangement(id, (zone, units, limits) -> moves)`,
  named by the zone (`arrangement`, or `FlightZone.Grouping`): you get every craft of the zone with its place in blocks
  and in space, and return where those that may move go. `FlightGroups.arrange`, the engine's, stays callable.
  A zone may also keep the engine's grouping with its own distances.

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
  `entry_y`. The engine does not look at the terrain: set `entry_y` above it, or choose the place in
  `AtmosphereEntryEvent`.
- **What an entry does is yours.** A body may write its own in the component `eriniumspace:atmosphere_entry`
  (`AtmosphereEntry`, data pack or `AtmosphereEntry.KEY.set`), every field optional, the server's setting otherwise:

  ```json
  "components": {"eriniumspace:atmosphere_entry": {
      "factor": 1.5, "speed": 40, "level": false, "surface": "mymod:base",
      "effect": "mymod:plasma", "veil_ticks": 80}}
  ```

  Then `AtmosphereEntryEvent` has the last word: cancel it, or change `setSurface` (any surface of the body),
  `setArrival`, `setVelocity` (from the speed at the moment of the passage), `setOrientation`, `setEffect`,
  `effectData()` and `setMinimumTicks`. A speed the body or you choose is said again to the craft until it takes it
  (AxionEngine holds a craft while its chunks load). It may be posted again for one arrival while the chosen world is being made: set
  your choices each time. `AtmosphereExitEvent` has `setEffect`, `effectData()` and `setMinimumTicks` too; a trip leaving a surface wears the
  veil its body writes. To dress
  entries, declare a `PassageVeil` under **your own** id and name it on your bodies or in the event: two mods never claim
  the same one, and Forge's event priority says who decides.
- `travel`, `park`, `release`, `land` and `fly` take the craft with them; during a trip it waits, held, in the zone.
  Without a flight zone, a craft whose body lasts cannot leave its world (`UNREACHABLE`).
- **A vessel whose craft is between two worlds refuses `travel`, `park`, `release`, `land`, `fly` and `abort` (`BUSY`).**
- What is docked to the craft goes with it (see **Coupling**). Attachments that cannot go (to a block, or to a vehicle
  left behind) are undone first (`VesselUndockEvent`, cancel it to keep the craft where it is), and only once every body
  has said it can change world. If the change then fails, the attachments to another vessel's body are made again with
  `PilotableBody.dock`, from the end that had made them when the service knows it (a link read back after a restart
  is made again from the end in transit); one anchored to a block is made again with
  `PilotableBody.anchor` (the engine's AxionEngine body has it; write it in your own body). Both vessels are told `VesselLinkEvent.Restored` for each link made again. A failed passage
  puts the crew back in their seats and lifts the veil of every client. `EntityTravelToDimensionEvent` is posted for
  AxionEngine craft; cancelling it leaves craft and crew where they were.
- The craft arrives as it is at the moment of the copy, not as it was when the passage was asked: the veil lasts, and a
  craft turns during it. Orientation, the way people standing on it are placed and, for `AtmosphereExit` and entry, the
  spin are taken then.
- `TakeoffEvent` (cancel it to put the craft back on its last ground place) and `LandingEvent` follow
  `PilotableBody.grounded`. An AxionEngine craft of any kind reads it from its contacts; **a body of your own that does not
  override `grounded` never takes off nor lands**.
- **The note of a passage stays until both worlds are saved.** The fleet is written at once, the chunks and players
  only at the next save: after a hard stop in between, the craft may be in only one of the two worlds (the note is erased
  only once both are on disk). The note keeps the
  state of the vessel before the passage, and the world it left. A craft found where it arrived takes the arrival state;
  a craft found where it left takes the former state back; two craft carrying one vessel, one in each world, are not
  deleted: the one that is where the vessel says it is stays its body, the other is held (`eriniumspace:duplicate`) until
  an operator removes it, or frees it (`/space craft free`, `VesselService.freeBody`). A world saved while the other is not (the
  craft left the first and the second never reached the disk) cannot be repaired by this engine; only the physics engine's own
  capture and journal can.
- **Your own `PilotableBody`**: implement `canChangeWorld` and `changeWorld` together to be moved with its state. The
  default of `canChangeWorld` is `false`, and the engine asks it **before** it ejects anyone or undoes an attachment: a
  lasting body that keeps the defaults is left where it is, with nothing touched and no event published, at each retry.
  A body that does not last is released and asked again from its provider in the arrival world, only when the vessel
  keeps a body there (flying or landed). A trip does not carry it, nor its crew, unless its provider says
  `travelsWithCrew()`: it then goes to the flight zone with them and waits there, held, as a lasting craft does.

## The day, the weather and the seed of a world

Every dimension except the Overworld gets its time and its weather from the Overworld, and Minecraft ignores what is
written to them. The engine gives a world its own, driven by a **law** you choose, for any loaded world, the
Overworld included.

- `SpaceService.dimensions().setClock(key, law, params)` and `setWeather(key, law, params)`: the setting is saved, and
  it is read every `dimensions.clockTicks` / `dimensions.weatherTicks` ticks (`docs/CONFIGURATION.md`). `null` gives the
  world back to Minecraft's time or weather. The Overworld keeps the game's until you give it a law (by this call, the
  command, or a surface that declares one): **every world without a law of its own then follows the Overworld's law**, as
  they follow its time and weather otherwise. The Overworld's data is not replaced: the engine writes the day after each
  of its ticks and the weather at each reading, so a `/time set` or a sleep is taken back. A
  world without sky (`has_skylight: false`) or under a roof takes a weather too: rain and lightning follow the highest
  block of a column and the biome, as elsewhere, so nothing falls under a roof.
- Built-in laws, under `eriniumspace:`: `body_rotation` (`{body, ticksPerDay, phase}`: the day follows the rotation
  period of the body, by default the one this world is the surface of), `fixed` (`{time}`), `fixed_weather` (`{rain,
  thunder}`), `seeded_cycle` (`{period, rain, thunder}`: weather drawn from the seed of the world and the universe
  time, nothing saved, the same everywhere the same seed is used) and `clock_linked` (`{body, period, rain, thunder,
  season, seasonPeak, daily, dayPeak, phase, year}`: like `seeded_cycle`, but the chance of rain of a period, read at
  its start, rises and falls with the year and the day of the body. `season` is added at `seasonPeak` (a share of the
  year) and taken away half a year later; `daily` the same over the day (`dayPeak`: 0 sunrise, 0.25 noon; `phase` as for
  `body_rotation`). `year` is in universe seconds, by default the orbit of the body around its star).
- Your own laws: `RegisterSpaceEvent.levelClock(LevelClock)` and `levelWeather(LevelWeather)`. `dayTime` returns ticks of
  Minecraft's day (a negative value is read as 0: Minecraft takes a negative time for "daylight frozen"); `at` returns a
  rain and a thunder from 0 to 1, which the world moves towards a hundredth a tick, as Minecraft's own weather does;
  Minecraft's rules then apply (it rains for the game above 0.2; lightning needs thunder × rain above 0.9). A law that throws leaves the world to Minecraft's
  time or weather, the error is logged once a minute, and the setting stays.
- **A law that is not declared** (mod removed) or whose saved parameters were written by a newer version of its mod
  leaves the world to Minecraft's time or weather. The setting is kept as it is: put the mod back and the world follows
  its law again. `DimensionService.info(key)` names it.
- **A law declared by a surface follows its definition**: changed or removed (data pack reload, `BodyService.put`), the
  world follows. A law set by an operator, a mod or a provider's plan is never replaced.
- **The time of the universe** can be set, forwards or backwards: `SpaceService.setTime(seconds)`, or `/space time set
  <seconds>` and `/space time add <seconds>`. Clients follow at once and `UniverseTimeSetEvent` is posted. Trips, lifetimes
  and laws follow the new time; space events jumped over go to the history without being announced.
- Sleeping does not skip the night in a world whose time follows a clock (`dimensions.sleepSkipsClockedNights`).
- What a world keeps of its own once the engine has taken its data: its day, its weather and its spawn point, and what
  you give it below. The rest (other rules, other timers) stays the Overworld's.
- **Its own border, game rules and difficulty** (any world but the Overworld, saved with it):
  `dimensions().ownBorder(key)` returns a `WorldBorder` of its own to drive with Minecraft's API (the engine sends it to the
  players there; `shareBorder` gives the Overworld's back), `setGameRule(key, rule, "value")` and `setDifficulty(key,
  difficulty)` (`null` follows the Overworld again). A client still shows the server's difficulty, and keeps the server's
  value of the rules it is told (`reducedDebugInfo`, `doImmediateRespawn`, `doLimitedCrafting`). The daylight and weather
  cycle rules have no effect in such a world (Minecraft only runs them in the Overworld): use a law.
- **The seed.** `ServerLevel.getSeed()` is the one of the game unless a world has another: the engine keeps one per world
  in its saved record, read **before** the worlds are built, and `/space dimension seed <world> <seed>` writes it for the
  next start (refused when the world already has terrain, because it cannot change). A number is used as it is, any
  other text becomes a number by a fixed hash. `Seeds.derive` (in the engine's core) derives the seeds of worlds from
  the universe seed `SpaceService.seed()`, a given key always giving the same seed.
- `/space dimension list | info | clock | weather | seed` (permission level 3) shows and changes all of this.
- **Not verified in a real client**: how a very fast clock looks (a client advances its time by one tick per tick and is
  corrected every 20 ticks), and the sky and rain rendering of a world other than the Overworld.

## Worlds created during play

`SpaceService.dimensions()` creates, unloads, reloads and removes worlds while the server runs. Each call returns a
`CompletableFuture` that completes **at the end of the server tick**, never in the stack of the caller: Minecraft walks
its list of worlds during a tick, and changing it then would break the walk. Two requests of one tick run in the order
they were made. **Never `join()` such a future on the server thread**: it would wait for the end of the very tick it
blocks. A future still waiting when the server stops is cancelled.

Where an error arrives depends on what it is. An argument that can never be right is an **exception of the call**, at once
and nothing is asked: `NullPointerException`, `IllegalArgumentException` (a key that has no folder of its own, a dimension
type that is not declared, a stem that cannot be written), `IllegalStateException` (called off the server thread: these four
calls are for the server thread only). Anything that depends on the state of the server **at the end of the tick** arrives
**through the future**: a refusal (`SpaceRefusedException` with a reason) or a failure. We chose this split because the first
kind is a programming error that retrying never fixes, and the second cannot be known when calling (two requests of one
tick each see what the previous left).

A key is a folder: a created world lives in `<world>/dimensions/<namespace>/<path>`, so the key refuses an empty segment,
`.`, `..` and a segment ending with a dot (Windows drops the dot: `a.` and `a` would be one folder), and its folder never
contains the folder of another world nor sits inside it (`ns:a` and `ns:a/b`: `in_use`).

```java
LevelStem stem = new LevelStem(typeHolder, myGenerator);        // a declared dimension type, any generator
space.dimensions().create(key, stem, seed).thenAccept(level -> /* the world exists */ { });
space.dimensions().unload(key);  // false: a player or an AxionEngine craft is in it, or it is not a created world
space.dimensions().load(key);    // gives the world back, blocks and state as they were
space.dimensions().remove(key);  // the folder is set aside, never deleted; in_use while a region or a vehicle is there
```

- **`create`**: `DimensionCreateEvent` (cancelable; a listener that throws refuses too) is published first, then what the
  engine is about to do is written to disk, then the world is built and added, then written as loaded. The same key with
  the same stem and the same seed gives the world back; another stem or seed is refused (`in_use`): `setStem(key,
  stem, evenIfBlocksAreLost)` changes the type or generator of an unloaded world without touching its files (blocks outside
  a smaller height range are lost), and `setSeed` its seed. The seed is read by
  `ServerLevel.getSeed()`, so terrain, structures and clients use it. The stem is written with Minecraft's own codec: its
  dimension type must be declared (an inline one is refused at the call, `IllegalArgumentException`), its generator may
  be anything the codec writes, including inline noise settings that were never registered. The world gets its own spawn
  point, `(0, sea level + 1, 0)`, and its own saved state (spawn point, and day and weather when a law drives them). It
  also gets the server's mob-spawning settings (`spawn-monsters`, `spawn-animals`, peaceful difficulty), as the worlds of
  the startup do. `DimensionCreateEvent` is published **once per new world**: reopening a world the engine already has
  (the same key, stem and seed again, `load`, the resume at startup) does not publish it. If the opening fails halfway
  (Minecraft refuses, or a `LevelEvent.Load` listener throws), the world is closed again, nothing stays loaded and the key
  stays free.
- **`unload`** answers `false`, the world staying as it is, while a player or an AxionEngine craft is in the world (or AxionEngine
  cannot say which craft are: when in doubt the world stays), while a passage (`TransitService`) leaves it or arrives in
  it, while a freed parcel of it is being emptied (not one set aside), while a chunk hold keeps it loaded (see *Keeping chunks
  loaded*), and while an entity is where the ones on the disk cannot be read: Minecraft cannot write that chunk, and would
  wait for it for ever (the log names the entity; `CONFIGURATION.md` says what to do). Entities of that kind in a freed parcel
  are removed first, with what they leave, even if others then keep the world. What they leave may leave something in turn: this
  is done ten times in a row at most, then the answer is `false`, and asking again goes on from there. A
  listener of `LevelEvent.Unload` that throws does not keep the files open: the world is closed and written as unloaded, then
  the listener's error comes back through the future.
- **`remove`**: `DimensionRemoveEvent` (cancelable). Refused with `in_use` while a region, a vehicle, a player, an
  AxionEngine craft, a passage or a parcel being emptied (not one set aside) is in the world (a removal resumed after a failure checks again).
  Chunk holds do not refuse it: they are released with the world. Nor does an entity Minecraft cannot write: the log says it
  is not in the folder. Only if a mod makes another one appear each time one is taken out, ten times in a row, does the removal
  fail: the world stays open, and the removal goes on from there when it is asked again or when the server starts. A listener of
  `LevelEvent.Unload` that throws does not stop it: the world is removed, then the listener's error comes back through the
  future (`info(key)` says `REMOVED`). The folder goes to
  `<world>/eriniumspace/removed/<namespace>/<name>-<date>`; the key may be created again, from scratch.
- **Stopped in the middle**: the engine writes the phase of each world (creating, loaded, unloaded, removing, removed)
  to disk **before** the step it announces. At the next start a world that was loaded is opened again, a creation that
  was interrupted is finished, and a removal that was interrupted is finished (the folder is set aside, whether or not
  it had been moved). Never two worlds under one key.
- **Opening a world** also puts back what Minecraft only does at startup: the chunks `/forceload` holds and the tickets of
  `ForgeChunkManager` (their validators are called). Without it a world created during play would lose its tickets at
  every reopening; the engine does it for you.
- **Limits**: `dimensions.maxCreated` and `dimensions.maxLoaded` (`docs/CONFIGURATION.md`), `limit_reached` beyond.
- `/space dimension create <key> <template> [seed]`, `load`, `unload`, `remove` (permission level 3): `<template>` is any
  dimension a data pack or a mod declares, used for its type and generator.
- **Memory.** Unloading removes a world from Minecraft's list and everything the engine added; with AxionEngine of
  25/12 or later the world is collected right after (measured: 89 ms to 978 ms, with a craft that flew in it or that was
  inside when it closed; about 0.3 s without any craft). AxionEngine snapshots before that kept a world where a craft flew
  (request D8 of `docs/BESOINS-AXIONENGINE.md`, delivered on 25/12): with one of them, a mod that creates and removes many
  worlds with craft in them must expect the memory to grow.

### What Minecraft does not let a created world be

- **A dimension type, a biome or a damage type that is new cannot be created during play**: the registries reach the
  clients when they connect. A created world reuses a dimension type and biomes declared in advance (height, sky,
  ambient light, `fixed_time`, effects). Variety of terrain is free (inline noise settings, any generator); variety of
  *type* has to be declared in a data pack.
- **A created world is not in the `LEVEL_STEM` registry**: code that walks it does not see the world, code that walks
  `MinecraftServer.getAllLevels()` does. `DimensionService.all()` lists both and `DimensionService.stem(key)` gives the stem
  of either. The engine does not write into the frozen registry: Minecraft would save it in `level.dat`, which would not
  load again once the world is removed.
- **The type of a loaded world never changes** (the field is final): `unload`, `setStem`, `load`.
- Command suggestions (`/execute in …`) of a client already connected do not know a world created after it connected (the
  list comes with the connection); the command itself works.
- **The border, the game rules and the difficulty are the Overworld's** for every world that is not the Overworld; only
  the day, the weather, the spawn point and the seed are the world's own.

## Keeping chunks loaded

`SpaceService.chunks()` keeps rectangles of chunks loaded, and ticking if asked, **without any player near**: a factory that
works alone, a station whose blocks must keep running. A hold survives a restart (it is written to disk before the call
returns), has an owner you choose, and ends when you release it, when its lifetime is over, or when the region or the world
it was made for is removed.

```java
ChunkHold hold = space.chunks().request(dimension)
        .chunks(0, 0, 3, 3)          // chunk coordinates (block / 16), both ends included: 16 chunks
        .owner(machineId)            // any UUID: the limits are counted per owner
        .ticking(true)               // full chunk ticks (random ticks, spawning) with no player near; false: loaded only
        .lifetime(3600)              // REAL seconds (a clock at x300 or a skipped hour does not shorten it); omit to last until released
        .reason("ore factory")       // shown by /space holds
        .hold();
space.chunks().release(hold.id());   // or releaseAll(machineId)

space.regions().keepLoaded(region.id(), true);               // a region's boxes, released with it
space.regions().keepLoaded(player, region.id(), true);       // for a player: NOT_ALLOWED unless operator or granted
```

- **`.box(Box)`** takes the chunks a block box touches (height ignored). A zone can span at most 1 875 000 chunks from the
  centre of the world in each direction, and `.owner(...)` and a zone are mandatory (`IllegalStateException`); a lifetime
  that is not positive or a minimum above a maximum is an `IllegalArgumentException` at
  the call. A request serves once.
- **Refusals** (`SpaceRefusedException`, at the call, nothing changes): `LIMIT_REACHED` when `chunks.maxPerOwner` or
  `chunks.maxTotal` would be passed (counted in chunks, not holds; `0` means no limit), `NOT_ALLOWED` when the hold must tick and
  `chunks.allowTicking` is `false` (or the player has no right), `UNREACHABLE` when the world is not loaded.
- **The chunks arrive over the next ticks**, `chunks.laidPerTick` at a time: Forge loads a chunk entirely the moment its
  ticket is laid. `hold()` returns at once; poll the level, or release/expiry, if you need to know. A hold asked for in a
  batch that is later abandoned leaves nothing behind.
- **A world with holds is not unloaded** (`DimensionService.unload` answers `false`); removing the world releases them. A
  hold of a world that is not loaded is suspended, not lost.
- **Whose right is `keepLoaded`?** `RegionService.mayKeepLoaded(player, region)`: an operator, or whoever the owner of the region
  grants `RegionService.KEEP_LOADED` through their `OwnershipProvider` (`may(owner, player, action)`). A mod that calls
  `keepLoaded(region, ticking)` without a player decides for itself.
- **What the engine does for you**: it registers its `ForgeChunkManager` validator (tickets under the mod id
  `eriniumspace`, one owner per hold), it removes tickets the registry does not know when a world loads, it lays again the
  tickets of the registry that are missing, and it puts the tickets back when it opens a world. Do not call `ForgeChunkManager`
  yourself for this: a ticket of ours that the registry does not know is removed at the next load.
- A mod removed from the server leaves its holds until they expire or an operator releases them (`/space holds release <id>`).
- **What `ticking` means.** A chunk kept without `ticking` is held like a `/forceload` chunk: loaded, and (measured with a
  hold of one chunk, 25/12) `isPositionEntityTicking` is true there: the level at which entities and block entities run. `ticking(true)` asks Forge for the chunk's full chunk ticks
  (random ticks, mob spawning) **even with no player near**, which a vanilla chunk only gets with one close (read in
  Forge's patch of `ServerChunkCache.tickChunks`, not measured by the engine).
- **A held chunk keeps its neighbours loaded too**: Forge's tickets are placed at the level of a forced chunk (distance 2),
  so the ring of chunks around a held chunk is loaded as well and the second ring is kept loaded (observed on 25/12: a chunk
  two chunks away from a held one did not unload). Count `chunks.maxTotal` as the chunks you ask for, not as what is
  loaded: a hold of 100 chunks in a square keeps about 196 chunks in memory.
- **Cost**: a chunk that only loads costs memory; one that gets full ticks costs those ticks too. The defaults (256 per owner, 1024 in all)
  are starting values, not measured limits.

## Capturing constructions

`SpaceService.structures()` turns a piece of the world into a **plan** (a `.bp` file), reads and writes Minecraft's own
structure files, and tracks the jobs that take more than one tick. This section is the half that reads; placing and moving are
in the next one.

```java
StructureJob<BlueprintInfo> job = space.structures().capture(new Id("mymod", "station/hangar"), dimension)
        .box(new Box(0, 64, 0, 31, 80, 31))        // or .region(regionId): only the boxes of the region, gaps stay empty
        .anchor("door", new BlockPos(0, 64, 16))   // a named block a later placement can hook onto
        .meta("name", "Hangar")                    // what the author says: any text, 256 entries, 4096 characters each
        .withEntities(true)                        // the default
        .overwrite(false)                          // the default: an existing plan of that name is IN_USE
        .actor(player)                             // null (the default) is trusted code
        .submit();                                 // every refusal is thrown HERE, before anything is read or locked
job.result().thenAccept(info -> ...);              // completes on the server thread; job.notes() says what was left out

space.structures().importResource(new Id("minecraft", "village/plains/houses/plains_small_house_1"));
space.structures().exportVanilla(id, path);        // a structure block can load it
```

- **The zone is locked while the job runs.** `RegionProtection` refuses every gesture that falls in it, for everyone, operators
  and machines included, and `RegionService.mayChange` answers `false` there. The lock judges the **target** of a change: a liquid, a piston or a machine that
  acts *into* the zone is refused, while a liquid that flows *out* of the zone onto a place outside it is not (nothing in the zone
  is written by that). The chunks of the zone are held (a `ChunkHold`
  whose reason starts with `eriniumspace:structure capture`), so a player leaving does not unload them. A job that ends
  (done, failed, cancelled) gives both back; a restart releases the holds a stopped capture left. A block another mod changes
  directly (`setBlock`, without a Forge event) is refused there too, unless `protection.guardDirectChanges` is off. Only block
  changes are seen: what a mod moves in or out of a block entity (a pipe filling a chest) still happens under the capture's eyes.
- **Refusals** (`SpaceRefusedException`, thrown by `submit()`, nothing changed): `TOO_LARGE` (over `structures.maxVolume`, or
  more than `structures.maxEntities` entities), `UNREACHABLE` (world not loaded, zone outside the world, a chunk of the zone
  or its entities not loaded, unless the request says `loadChunks(true)`), `NOT_ALLOWED` (a region of the zone refuses `RegionType.mayCapture`), `IN_USE` (the plan exists
  and you did not ask to overwrite it, **or an AxionEngine craft is in the zone**), `BUSY` (another capture is writing that
  name), `LIMIT_REACHED` (the chunk holds do not fit `chunks.maxPerOwner` / `chunks.maxTotal`). Bad requests are
  `IllegalArgumentException` (an anchor outside the zone, a name that cannot be a file on every system: empty or `.`/`..`
  segments, a trailing dot, a Windows reserved name, over 32 characters of namespace or 192 of path) or `IllegalStateException`
  (no zone, a request used twice, a call off the server thread).
- **Rights.** With an `actor` who is not an operator, `RegionType.mayCapture(player, region, access)` is asked of **every region
  the zone touches** (`access.action()` is `eriniumspace:capture`); the default is `mayInteract`, so whoever may use what is in
  a region may capture it. `RegionProtectionEvent` is posted for each answer. An operator passes; a call without an actor is trusted. There is no
  client packet that captures: `/space structure capture` (permission level 3) calls the same service.
- **What a plan keeps**: block states (written as Minecraft writes them, `minecraft:oak_door[facing=north,half=lower]`, properties
  in alphabetical order), the data of block entities (chests with their items, signs, beds…) without their position, and the
  entities of the zone without identity (`UUID`, `Pos`). A place a region mask leaves out is **empty** (`eriniumspace:void`),
  which is not air: a placement lays air on air and leaves an empty place alone.
- **How big a plan may be**: the settings decide (`structures.maxVolume`, `maxEntities`, `maxFileBytes`). The format itself
  holds one Java array, two bytes a place: at most 2 147 483 639 places and 65 536 different block states, and the memory to
  match (several copies of the array while a job runs).
- **What a plan leaves out, and says so in `job.notes()`**: players, always; entities that do not save; the data of a block
  over `structures.maxDataBytes` (its state is kept). Entities that are passengers are saved with their vehicle. A leash held by a fence knot
  or by an entity **of the zone** is kept; one held outside is not (named in `job.notes()`). Other references to a place in
  the world, written inside block or entity data, are **kept as written** and not rewritten.
- **Block by block.** `processor(StructureProcessor)` on a capture, a placement or a move sees every block (state and
  block data) and every entity, and returns what to keep, changed or not. Empty means: left out of the plan (capture),
  place left as it is (placement), **left at the source** (move). A processor that throws fails the job, which is undone.
  `space.structures().read(id)` gives back the content of a plan (`Blueprint`), to inspect it or to register a changed one.
- **Chunks that are not loaded.** `loadChunks(true)` holds them and waits (`structures.chunkWaitTicks`, 1200) instead of
  refusing. What only loaded chunks can tell (AxionEngine craft, number of entities, free places) is then checked by the job,
  which fails with the same message instead of `submit()` refusing.
- **AxionEngine crafts are refused, not copied.** AxionEngine cannot copy a craft yet (its M10); a plan holding half of one
  would be worse than none, so a capture with a craft in the zone is `IN_USE`, and one where a craft enters during the job
  fails. **Limit**: AxionEngine does not say how big a craft is, so only a craft whose entity touches the zone is seen; a hull
  that reaches into the zone from a craft whose entity is outside it is not.
- **Structure files.** `importResource` reads `data/<ns>/structures/<path>.nbt` through the data packs; `importFile(path, id)`
  reads any file (code decides the path; no command takes one). Blocks and their data are kept; a place the file does not
  write, and `minecraft:structure_void`, become empty places; entities are kept. A structure with several palettes imports the
  first. `exportVanilla` writes the empty places as absent blocks, which is how structure blocks save them; **anchors and
  `meta` do not leave** (Minecraft has no field for them). Block ids of mods that are not installed pass through: it is
  placement that will say it does not know them.
- **Plans built by code.** A mod that makes its places instead of drawing them (an asteroid shaped by a seed, a wreck) builds a
  `Blueprint` with `Blueprint.builder(sizeX, sizeY, sizeZ).block(x, y, z, "minecraft:stone").data(x, y, z, nbt).anchor("pad", x, y, z)...build()`
  and calls `space.structures().register(id, plan)`: the plan is written as a `.bp` file all at once and noted in the register, like a
  capture or an import (`IN_USE` if the name is taken, `TOO_LARGE` over `structures.maxVolume`, `maxEntities` or `maxFileBytes`,
  `LIMIT_REACHED` if the disk refuses the write, `IllegalArgumentException` for a name that cannot be a file, `IllegalStateException`
  off the server thread). `data(...)` takes the block entity as uncompressed NBT bytes (`NbtIo.write`). Two things to know:
  - **The plan lives until `delete(id)`, across restarts.** It is a file, not a value in memory. A mod that registers a fixed plan
    at startup finds it again at the next launch, and the second `register` is refused with `IN_USE`: write
    `if (space.structures().blueprint(id).isPresent()) space.structures().delete(id); space.structures().register(id, plan);`
    (or keep the plan and register it only once). A plan placed once is deleted once placed, and a stop in the middle of the
    placement leaves it: whoever registered it must find it again and delete it (the example sweeps the plans of its own
    prefix at the first tick of a server and every minute, and deletes the plan of a place that expires).
  - **`register` encodes, compresses and writes (with `fsync`) on the server thread**, whole: the cost of a big plan is the cost of
    a tick. The example's asteroid plan (13 x 16 x 13 places) is registered during the tick of the visit; its measure is in
    the plan of lot 3, task 11.

  The example does exactly this for its asteroids and wrecks (`Sites`): it registers the plan of the place a shuttle comes to, asks
  a `ChunkHold` on its zone **with no lifetime** (it releases the hold itself, and the region owns it; chunk holds count real seconds,
  not universe seconds), **waits until the chunks and their entities are loaded** (a placement refuses a zone that is not), places it
  with `anchor("pad")`, and lets the player out on the pad when the job is `DONE`. A refusal that can pass (another job holds
  the zone: `OVERLAP`; a limit reached: `LIMIT_REACHED`; `BUSY`; a chunk not there yet: `UNREACHABLE`) is retried until the
  real-time deadline `siteBuildWaitSeconds` (30 s), then the place is given up; any other refusal gives it up at once. Giving up
  forgets the place (region, plan, hold) and tells the visitors who wait, so the next visit starts again. A stop in the middle is
  undone by the engine from its journal, and the example builds the place again at the next visit (the region keeps a `Pending`
  flag until the job is done). The example's own file `eriniumspace_example-server.toml` has `siteBuildWaitSeconds` (real seconds,
  30) and `siteBlocksPerSecond` (0 = as fast as the engine allows; a small value shows the place being built, and is what
  `tools/serveur-dedie.ps1` uses to stop a dedicated server in the middle of one).
- **A hostile or damaged file is a refusal and nothing else**: a plan file has a version, a length and a checksum, its sizes
  are checked before anything is allocated, it is unpacked no further than its own announced size allows, and every count
  and length in it is bounded (`BlueprintCodec`). A file written by a newer engine is refused as such, not read. A structure
  file is read with a size bound on the unpacked data and the NBT reader's own quota.
- **A restart** matches files and notices again: a file with no notice is read and listed, a notice with no file is dropped,
  an unreadable file stays where it is and is reported (`/space check`), leftovers of a write (`*.bp.tmp`) are removed.
- **Not measured**: `structures.maxVolume`, `maxEntities`, `maxFileBytes` and `nanosPerTick` are starting values, not
  limits anyone measured.

`fr.eriniumgroup.space.core.blueprint` (`Blueprint`, `BlueprintCodec`, `Transform`, `Mirror`) is part of the public core API
and has no Minecraft in it: tools and tests can read, write and rotate plans without a server.

## Placing and moving constructions

```java
StructureJob<StructureResult> job = space.structures().place(new Id("mymod", "station/hangar"))
        .at(dimension, new BlockPos(100, 70, 100)) // where the plan's origin (or the named anchor) goes
        .anchor("door")                            // optional: this anchor goes at `at`
        .rotation(1)                               // quarter turns, 0..3
        .mirror(Mirror.NONE)
        .pace(200)                                 // optional: at most 200 places a second; 0 = the settings only
        .replaceNonAir(false)                      // the default: a place that is not free is OVERLAP, before anything
        .updateNeighbors(true)                     // optional: connect fences, let fluids flow… once all is written
        .loadChunks(true)                          // optional: wait for unloaded chunks instead of refusing
        .processor(myProcessor)                    // optional: change or leave out blocks and entities
        .actor(player)                             // null (the default) is trusted code
        .submit();                                 // every refusal is thrown HERE, before anything is written

space.structures().move()                          // copies a zone, then erases the source
        .from(dimension, new Box(0, 64, 0, 31, 80, 31))
        .to(dimension, new BlockPos(100, 70, 100))
        .submit();
job.result().thenAccept(result -> ...);            // StructureResult(placed, replaced, entities, skipped)
job.cancel();                                      // ROLLING_BACK, then CANCELLED: everything is undone
```

- **All or nothing, even across a crash.** What a batch is about to replace is appended to a journal and forced to disk
  **before** the batch is written. A failure, a cancel, a listener that cancels, or a crash undoes the zone: blocks, block
  data, entities, containers. At the next start, `Recovery` undoes every job that never committed; the job it creates ends
  `FAILED` with the failure "interrupted by a stop of the server". A move is undone on **both** sides: its source gets its
  blocks and entities back, its target is cleared as before. Details and the settings are in `docs/CONFIGURATION.md`.
- **The journal outlives the job until every world of its zones is saved.** When a job ends in memory its zone is handed back
  and its chunks are released, but its undo journal stays on disk, still undoable, until each world it touched has received a
  Minecraft save event **after** the end **and the disk has what it saved**; a crash before that undoes the whole job at the
  next start. The save event is posted before anything is written, so the engine then writes the changed chunks at the end of
  the tick and waits for the I/O workers of chunks and entities to force them to disk before it closes the journal. Nothing
  more is done when no journal waits.
- **A rollback that cannot finish is never abandoned**: the zone stays locked, the journal kept, and a recovery job with the
  same identifier undoes what the present worlds allow (a world that is missing is waited for; its part is undone when it
  comes back), then retries. `/space structure jobs` shows it and says which world it waits for.
- **A move never moves or discards a player**: players in the zone stay, a player riding a moved entity is set down (named in
  `skipped`). A move whose block data cannot be carried (over `structures.maxDataBytes`, or not savable) **fails before writing anything**. Its
  entities are taken one batch at a time, alive, and copied and removed in the same step: one that is gone by then is not
  copied. An entity too big to journal is left where it is and named.
- **Events** (on `MinecraftForge.EVENT_BUS`, server thread): `StructureStartEvent` (cancelable; before the first write, a
  cancel is `SpaceRefusedException(CANCELLED)` from `submit()`; the zones are already locked when it is posted: a listener that submits another job on them gets `OVERLAP`, and one that calls `job.cancel()` on the job or throws leaves nothing locked), `StructureProgressEvent` (cancelable; after each batch, a
  cancel undoes everything and the job ends `FAILED`), `StructureEndEvent` (final state: `DONE`, `FAILED`, `CANCELLED`). All
  three carry the job, the kind (`PLACE` or `MOVE`), the dimension and the box actually written. A listener that throws is a
  cancel.
- **Cause.** The BUILD-rights check of a placement or move is asked with the action `StructureService.JOB`
  (`eriniumspace:structure_job`) on **every region the written box touches**; with a closed dimension, the box must be covered
  by regions the actor may build in. The job's own writes are not refused by `RegionProtection` (the zone is locked to
  everyone else). An operator passes; a call without an actor is trusted.
- **Refusals** (thrown by `submit()`, nothing changed): `TOO_LARGE` (over `structures.maxVolume`, or taller than the
  world), `UNREACHABLE` (world, chunk or plan missing, zone outside the world), `UNREADABLE` (a damaged plan), `OVERLAP` (a
  place that is not free without `replaceNonAir`; a zone another job holds; a move whose source and target overlap, counted
  after the rotation), `IN_USE` (an AxionEngine craft in the zone), `NOT_ALLOWED`, `LIMIT_REACHED`
  (`structures.jobsPerOwner`, `structures.maxQueued`, the chunk holds, the disk), `CANCELLED`.
- **Semantics.** `replaceNonAir(false)`: air in the plan changes nothing; a block needs a free place (air, or something
  Minecraft lets be replaced, like grass). `true`: air in the plan erases, every block is replaced, and what was there is
  kept in the journal, not dropped on the ground. `eriniumspace:void` is never written. A block id of a mod that is not
  installed is not placed and is named in `StructureResult.skipped()`. Entities get new identifiers; rotation and mirror turn
  blocks (like Minecraft's structure blocks) and entities (position, facing, hanging blocks).
- **Neighbours** are not told unless `updateNeighbors(true)`: then, once everything is written, each written block takes the
  shape its neighbours give it and they are notified, over several ticks, like after a Minecraft structure.
- **Leashes** follow when their holder (fence knot or entity) is in the zone. A move leaves any other leash to Minecraft (it
  holds if the holder is near enough, else the lead drops); a plan does not carry it.
- **What it does not do** (limits, not bugs): positions written inside block or entity data (command blocks, lodestones, spawner targets) are not
  rewritten; an entity that enters a move's source after its transfer started stays (the entities are taken at their turn, not
  all at the start); one tick separates the journal's record of a batch from its write; a hanging entity whose support is replaced
  may pop off. An AxionEngine craft in a zone is refused until AxionEngine's M10.
- **Not measured**: `structures.blocksPerTick`, `jobsPerOwner`, `maxQueued` and the disk estimate are starting values.

## Protecting regions from machines and claims

A region's type decides what happens inside it (`RegionType`). The engine asks it for every gesture Forge reports: breaking,
placing, using a block or an item, hitting or using an entity, pistons, explosions, fire, flowing liquids, dispensers,
falling blocks, projectiles, mobs that grief, and the **hoppers** (below). It posts a `RegionProtectionEvent` for each
answer, so another mod can change it.

### What is protected, and what is not

| Always | When the region type asks | Never |
|---|---|---|
| Everything Forge reports as an event (list above) | `guardsModChanges()`: every block a mod changes itself (`setBlock`, a write into a chunk section), contraptions included | Pipes, conveyors, cables, item or fluid transport of other mods: Forge says nobody who takes |
| Hoppers and hopper minecarts (cause `RegionType.ITEMS`) | `guardsNaturalChanges()`: what vanilla does by itself from outside (tree growth, spreading, bubble columns), and the snow and ice of the weather | |
| Dispensers, fire, fluids, falling blocks (targeted mixins) | | |
| Fake players (machines) of mods that follow the rule below | | |

A mod that moves items without an event can only be held back by that mod asking the engine first
(`RegionService.mayChange`, below). A hopper is stopped by a mixin that applies only while no other mod has replaced the
same code: if it did not apply, the engine says so once in the log (`Another mod replaced code of ...
(eriniumspace$eject did not apply)`) and hoppers are then free.

### Who is protected, and against what

Each of these is the type's to decide; the defaults are what most games want.

- `protects(region, entity)`: whether an entity of the region is protected against a player's hits, uses and projectiles,
  and against explosions (which then ask `mayAffect`, cause `EXPLOSION`). Default: everything except players and monsters.
  Return `true` for them too to protect players and monsters as well.
- `mayHarm(region, access)`: whether an entity of the region may be damaged at all, whatever the damage: blows,
  projectiles, explosions, falls, fire, monsters. Living entities are asked through Forge's `LivingAttackEvent`; frames,
  paintings, boats, minecarts, end crystals, dropped items, experience orbs and armour stands are asked where Minecraft
  asks them whether they are invulnerable (mixin), so a mod's entity that follows that habit is covered too. Action
  `RegionType.HARM`, `access.target()`, `access.actor()`, `access.damage()`. Default: yes. Returning `false` makes a safe
  zone (an owner cannot break their own boat in it either: look at `access.actor()`); returning `false` when the damage
  comes from a player forbids PvP. `/kill` and the void go through it too: let them by with
  `access.damage().get().is(DamageTypeTags.BYPASSES_INVULNERABILITY)`.

```java
@Override
public boolean mayHarm(Region region, Access access) {   // no fight between players, mobs still hurt
    return !(access.actor().orElse(null) instanceof Player && access.target().orElse(null) instanceof Player);
}
```

**Operators** pass the rules of regions and vessels without their owner's rights (`OwnershipService.isOperator`). A pack
turns that off for everything with `permissions.operator_bypass = false`; a type refuses them on its own with
`operatorsBypass(player, region)` (`RegionType`) or `operatorsBypass(player, vessel)` (`VesselType`). The default rules of
both types only look at the owner's rights (`OwnershipService.may`): write yours the same way if operators must be held to
them. A structure job's locked zone stays closed to everyone, operators included.

**Limits per owner.** How many vehicles, regions, zones, held chunks or running structure jobs an owner may have comes
from the settings (`CONFIGURATION.md`), unless a rule of yours answers, for a team, a player or any owner of a provider:

```java
event.ownerLimit(new Id("mymod", "guild_slots"), (server, kind, owner) ->
        kind.equals(OwnerLimit.VESSELS) && owner.provider().equals(Guilds.PROVIDER)
                ? OptionalInt.of(Guilds.hangar(server, owner.key()))   // -1 no limit, 0 none
                : OptionalInt.empty());                                 // no opinion
```

The first rule that answers wins, in id order; then the Rank key and the Forge node of a player; then the setting.
Permission managers grant the engine's commands and limits through Forge nodes (`eriniumspace.command.zone`,
`eriniumspace.limit.regions`…).

**Overlapping regions** are refused unless both types say so (`mayOverlap`). A mod that puts several others together decides
without touching their types, with an `OverlapRule` (`RegisterSpaceEvent.overlapRule`): the first rule that answers wins,
in the order they were declared.

### Blocks a mod changes directly

A zone that a structure job holds refuses these changes too, for every mod. Beyond that,
a region type that answers `guardsModChanges()` with `true` also has the engine judge every block a mod changes without a
Forge event (`Level.setBlock`, `LevelChunk.setBlockState`, a write into a chunk section or into its palette). Refused,
the block does not change and `setBlock` answers `false`. Vanilla alone (growth, water, redstone) is not judged there: its mechanisms are protected
above. A type that answers `guardsNaturalChanges()` has it judged too, whenever a block, a fluid, an entity or a player is
acting (`access.mod()` is then `minecraft`): a tree planted outside no longer grows into the region, while the region's
own farms still work. Snow and ice laid by the weather start from the place they take: let by default, refused by a type
that looks at `access.state()`. The change is judged with action `RegionType.MOD_CHANGE`: `access.previous()`, `access.state()` (the new one),
`access.mod()` (the mod id, or `mixin` for code a mod added to the game), and what was running:

| What was running | Judged by |
|---|---|
| A player's gesture (using a block or item, breaking, clicking in a screen, their tick) | `mayModify`, or `mayInteract` when the block stays the same block (a door, a switch) |
| An entity's tick (a mod's creature or machine entity) | `mayAffect`, `access.actor()` = the entity |
| A block, block entity or fluid ticking | `mayAffect`, `access.origin()` = that block |
| Anything else (a queued network message, a scheduled task) | `mayAffect`, neither actor nor origin |

The default `mayAffect` lets in only what starts inside the region, so a base's own machines work and a quarry outside does
not eat into it. A mod that acts outside those paths says for whom: `space.regions().actingAs(player, () -> ...)`, a fake
player included. A type may also trust some mods: `access.mod().filter("mymod"::equals).isPresent()`. Every answer posts a
`RegionProtectionEvent`. `protection.guardDirectChanges = false` turns it all off.

**Cost.** When no registered type asks, a block change costs one field read more. Where a type watches, a change by a mod
walks the call stack: measured on the mini PC by `BlockGuardGameTests.theGuardCostIsSaid` over two runs, 21 to 35 µs per
judged `setBlock` (18 µs per judged palette write) against 0.5 to 1.5 µs outside any region (not a benchmark).

**A replaced section.** A mod may put another `LevelChunkSection` object into a chunk (`chunk.getSections()[i] = …`):
writing into a Java array calls nothing. Where a type watches, the engine compares the sections of the loaded chunks at
the end of each tick (about 0.5 ms for 2000 loaded chunks, two single measures on the mini PC), judges what a new one changes inside such a region (`access.mod()` is then `unknown`, neither actor
nor origin) and puts the refused blocks back. Until the end of the tick the mod's section is the world's.

### Machines are fake players

Forge's `FakePlayer` is how most mods act as "someone" without a player. The engine never judges one as a player: it is not an
operator, it has no build right of its own, and the type of the region sees **cause `RegionType.MACHINE`** with
`Access.fakePlayer()` true, answered by `RegionType.mayAffect(region, access)` (the rule of mechanisms; the default lets in
what starts inside the region). One more way in: a mod that knows whose machine it is registers a `MachineOwners`.

```java
event.machineOwner(new MachineOwners() {
    public Id id() { return new Id("mymod", "quarry_owner"); }
    public Optional<Owner> ownerOf(ServerPlayer fakePlayer) {      // empty: "I don't know this one"
        return Quarries.ownerOf(fakePlayer.getUUID()).map(Owner::player);
    }
});
```

The machine then has the rights of that owner, **in a region that has an owner**: the same owner, or a player to whom the owner
of the region gives the right (`OwnershipProvider.may`, build or use). An operator's rights do not pass to a machine, a region
without an owner stays closed to machines, and a resolver that throws counts as "I don't know" (the next is asked).

### A mod that moves blocks asks first

```java
if (space.regions().mayChange(level, pos, RegionType.MACHINE, fakePlayer)) { level.setBlock(pos, state, 3); }
```

`RegionService.mayChange(level, pos, cause, actor[, origin])` answers as the engine would for an event of that cause (same
rules, same `RegionProtectionEvent`). With a fake player as `actor` it judges the machine as above; with a real player and
`Actions.BUILD` / `Actions.INTERACT` it judges the player; with another cause (`RegionType.PISTON`, `FLUID`, ...) it applies
`mayAffect`, `origin` being where the move starts. Server thread only.

### Order with claim mods (FTB Chunks and the like)

- The engine's listeners are subscribed **when the server starts**, at the priority of the setting `protection.priority`
  (default `NORMAL`, see CONFIGURATION), and never receive an event that another mod already cancelled: **a refusal or a
  claim of another mod stands, the engine does not undo it.**
- A region's refusal always applies after what ran before it: if another mod allowed by force (`Event.Result.ALLOW`) first,
  the engine still refuses. A mod that runs **after** the engine can still lift it: that is the price of `NORMAL`; set
  `LOWEST` to make the engine the last word (then it also sees everything another mod cancelled at a higher priority, and
  stays silent about it).
- `RegionProtectionEvent` is posted for each judgement: a claim mod can add its own refusal there, or the engine's answer can be
  read to explain a refusal.
- Not checked against a real claim mod (none is in the test pack): what is tested is the order with listeners of our own
  at every priority.

### Fake players leak: give them back

A fake player kept after its world is closed holds the world in memory. Measured on 25/12 (the engine's test
`aFakePlayerKeepsAClosedWorldUntilItIsGivenBack`): a world that had a fake player judged in it was still reachable 8 s
after its close, through `PlayerList.advancements` (the map, keyed by the fake player's UUID, that
`ServerPlayer`'s constructor fills) -> `PlayerAdvancements` -> the `FakePlayer` -> its `ServerLevel`; a world that never had
one was collected in 0.3 to 3.6 s (depending on the run), and the first one was collected 130 to 215 ms after the fake player was given back. AxionEngine's
note (ADR-226) names two more holds that the test does not isolate one by one: the `CriteriaTriggers` listen to the fake
player's `PlayerAdvancements` until `getAdvancements().stopListening()` is called, and Forge's static
`FakePlayer$FakePlayerNetHandler.DUMMY_CONNECTION` keeps the packet listener of the last one.

The engine builds no fake player, so it has nothing to give back: **a mod that builds one gives it back itself** when its
machine or world goes away: `stopListening()`, remove its UUID from the maps of `PlayerList` (`advancements`, `stats`), and
forget the dummy connection's listener. The engine's test helper `FakeMachines.forget` is a working recipe (it does all three
by reflection; a mod should prefer an access transformer).

## Your first flying vessel

This walks through the example's skiff: a two-seat craft with a fuel tank, a battery, a rope socket and a controller,
that lifts off a planet, crosses the flight zone and lands on the Moon. Every file named below is in
`space-example/`; copy them and change the names. You need Erinium Space and AxionEngine (which draws, simulates and
seats the craft; Erinium Space carries it from world to world). Without AxionEngine your vessel still exists, travels
by its trajectory and can be saved, but has no craft: nothing below throws, it just finds nothing to move.

**1. A model.** A glTF binary (`.glb`) whose root node is the craft. AxionEngine reads what a node is from its
`extras.axion.role`; its front is `-Z`, its right `+X`, its top `+Y`. You need: meshes to draw, one box with the role
`collider` (what the craft bumps into), one empty node per seat, one for the thruster (it pushes along its own `-Z`)
and one with the role `socket` for each rope or hitch. The example writes its model from a short script,
`tools/skiff-model.py` (standard library only), into `src/main/resources/axion/models/skiff.glb`; Blender works as well
(AxionEngine's own guides say how to name and orient nodes).

**2. A definition.** `src/main/resources/axion/definitions/skiff.json`, read by AxionEngine. The parts that matter:

```json
"energy": { "stores": [
  { "name": "fuel", "carrier": "eriniumspace_example:fuel", "capacity": 20.0, "unit_mass": 0.75 },
  { "name": "battery", "carrier": "axion:electricity", "capacity": 1.0 } ] },
"propulsion": { "thrusters": [
  { "name": "nozzle", "node": "tuyere", "drive": "direct", "axis": [0, 0, -1], "max_thrust": 4000.0,
    "store": "fuel", "consumption": [[0.0, 0.0], [1.0, 120.0]] } ] },
"seats": [
  { "name": "pilot", "node": "siege_pilote", "role": "driver",
    "controls": ["throttle", "brake", "steer", "pitch", "roll", "yaw"] },
  { "name": "passenger", "node": "siege_passager", "role": "passenger" } ],
"sockets": [ { "name": "anchor", "node": "ancre", "accepts": ["rope"], "max_force": 30000.0, "rope": { "length": 8.0 } } ],
"vehicle": { "controllers": ["eriniumspace_example:skiff"] }
```

The thruster burns the fuel while it pushes; seats, sockets and stores are what `PilotableBody` (`seats()`, `energy()`,
`dock`) shows to Java. Pitch, roll and yaw need schema 14 or later (the example uses 18). AxionEngine checks the file
against its schema when it loads and says what is wrong in its log; a definition it refuses leaves your vessel without a
craft.

**3. A controller.** AxionEngine moves nothing by pitch, roll and yaw by itself: a controller turns what the pilot asks
into forces and torques every physics tick. The example splits it in two so that the rules are tested without a game:
`skiff/SkiffFlight` is plain arithmetic (turn rates follow the stick, the weight is carried in the air, the brake
settles the craft on a gentle descent, a governor caps the speed) and `skiff/SkiffController` only copies numbers
between AxionEngine's `VehicleView` and `ControllerOutput`. Gravity is read, never assumed: in the flight zone it is
zero and the same controller flies in space.

**4. Hand both to AxionEngine.** Once, at `InterModEnqueueEvent`, in a class that is only used when AxionEngine is
loaded (`skiff/SkiffContent`):

```java
InterModComms.sendTo(AxionContent.MOD_ID, AxionContent.REGISTER, () -> (ContentProvider) registrar -> {
    registrar.registerFolder("axion/");                       // definitions and models of your jar
    registrar.registerController("skiff", new SkiffController());
});
```

**5. A vessel type.** What Erinium Space needs to know (`skiff/Skiffs.type()`, declared in `RegisterSpaceEvent`):
the definition to make the craft from (`definition`), how many people it holds, and what to do once the craft exists
(`bodyAttached`: fill the tanks of a new craft; a loaded one keeps what it had). `clientData` is what your own screen
may read on the client. Then `vessels().request(type).landed(body, surface, at).create()` puts one on the ground; the
engine embodies it as soon as the chunk is there.

**6. A flight zone.** Craft that climb past a surface's `exit_y` need somewhere to fly: a dimension of your own and a file
that names it as the flight zone of a star system, `data/<ns>/eriniumspace/flight/<name>.json` (format in
[`CONFIGURATION.md`](CONFIGURATION.md); the example's is `sol.json` over `dimension/flight.json`, a flat void). The
engine sets that dimension's gravity and air to nothing. A craft entering an atmosphere again arrives at the surface's
`entry_y`, falling at 20 m/s at most, nose level (the server's defaults: a body or `AtmosphereEntryEvent` chooses
otherwise).

Where the craft appears in space is yours to choose: the engine proposes a low orbit, 2.5 radii from the centre, and
`AtmosphereExitEvent.setAnchor` replaces it. The example puts its skiff 1.3 radii straight above the body it left
(`server/Events.leftAtmosphere`, `Motion.fixed(0, 1.3 * radius, 0)`): +Y in space is up in the flight zone and the craft
keeps its velocity relative to that body, so the planet is under it and it keeps climbing away. An anchor closer than the
entry threshold (`entryFactor`) is pushed out past it.

The low orbit is the body's: component `eriniumspace:low_orbit` (`LowOrbit`, `LowOrbits.KEY`), every field optional —
`{"radii": 1.2, "period": 90, "eccentricity": 0, "inclination": 0.9, "ascending_node": 0, "argument_of_periapsis": 0,
"phase": 0}`; 2.5 radii, 600 s and 0.35 rad of inclination without it. Orbit destinations use it too.

**7. Try it.** In the example, as an operator: `/space skiff spawn` (on the nearest launch pad, else a few blocks ahead),
`/space skiff board` (pilot) or `/space skiff board passenger`, then drive with the movement keys and the numeric keypad
(pitch, roll, yaw), or let the autopilot fly: `/space skiff goto eriniumspace_example:moon`. `/space skiff dock` ties
the rope of the nearest other skiff to yours, `/space skiff undock` unties it. The autopilot (`skiff/Autopilot`,
`skiff/Guidance`) uses only what a pilot has: the levers (`VehicleControl.drive`) and `SpaceService.poseOf` for where
the target is.

**8. Test it.** `SkiffFlightTest` and `GuidanceTest` check the arithmetic without a game. `SkiffGameTests` (run with
`:space-example:runGameTestServer`) loads the definition, takes off, flies a whole trip to the Moon with a player aboard
as the one who keeps the chunks loaded, and ties a second skiff by its rope. With `-PaxionOff` it checks that a skiff is
a vessel without a craft and that nothing throws.

## What is out there: sectors (Java)

Every body and every system carries a grid of cubes, `objects.sectorSize` metres wide: the **sectors**. The grid moves and
turns with its body. The sectors near a player, or near a craft with a player aboard, are active (`sectors.activeRadius`).

**Putting things in space.** A `SectorFiller` is called once for each sector it wants, the first time someone comes near:

```java
public final class Rocks implements SectorFiller {
    public Id id() { return new Id("mymod", "rocks"); }

    /** Asked for every sector around everyone who moves: answer fast. */
    public boolean fills(SectorKey sector, MinecraftServer server) {
        return sector.frame().equals(Ref.body(new Id("mymod", "ringed"))) && Math.abs(sector.y()) <= 1
                && SpaceApi.require(server).sectors().dominates(sector);
    }

    public void fill(SectorContext context) {
        Random random = new Random(context.seed());
        for (int i = random.nextInt(4); i > 0; i--) {
            Vec3d at = context.sector().centre(context.size()).plus(new Vec3d(random.nextInt(900) - 450,
                    random.nextInt(900) - 450, random.nextInt(900) - 450));
            context.spawn(MyMod.ROCK, new Anchor(context.sector().frame(), Motion.fixed(at.x(), at.y(), at.z())),
                    new CompoundTag());
        }
    }
}
```

```java
event.sectorFiller(new Rocks());   // RegisterSpaceEvent
```

- **All or nothing.** If `fill` throws, whatever it made through the engine is undone, the error is logged, and it is called
  again the next time someone comes. Other fillers are not affected.
- **Once each.** The mark is saved per filler: a mod added to an old world fills in turn the sectors others filled before it.
- **Same seed, same content.** `context.seed()` depends on the seed of the universe, the sector and the filler only.
- **Whose grid.** Someone fills the sectors around them in the grid of the body that dominates where they are, or of the system
  if none does: `space.sectors().at(position)` says which one a place is in. At the edge of the reach of a body, a sector of its
  grid and one of the system's may cover the same place. `dominates(sector)` says whether the frame of a sector dominates at its
  middle: a filler that asks it, as above, does not make a place twice, but for the cubes that cross that edge. A moon passing by
  wakes the sectors it already has, without making new ones; they are looked for every 10 ticks.
- **What `fill` makes without `context.spawn`** (a vessel, a zone) is undone with the rest if it throws, but does not belong to
  the sector: it stays when the sector is taken back, and the next `fill` makes a second one. Give it a name you can look for,
  or answer `false` in `mayReclaim`.

**Taking it back.** What was made stays for good, unless `sectors.reclaimUntouchedHours` is on. A sector nobody came back to is
then taken back whole, and filled again the next time someone comes. The engine keeps it by itself:

- if one of its objects was changed or removed by anything but the filler, or is near someone now;
- if something is anchored to one of them: an object, a vessel (where it is, goes or comes from), a region, a zone, an event that
  is on, planned, or that a chain or a scenario will start there, the viewpoint of a player, a hold, a `ProximityWatch`;
- if an event is going on there, or somewhere in its system that nobody can tell because its law fails;
- if the mod of a filler, or of one of the objects, is missing;
- if its own record was lost with a damaged file and some of its objects are left: nobody knows any more whether someone changed
  it. The fillers whose objects are still there are not asked again; the others are;
- and no sector at all is taken back while a record of the save cannot be read or a damaged file waits to be dealt with
  (`/space sector info` tells which), nor while nobody can tell where a vessel goes or what an event hangs on: a missing mod, a
  key this engine cannot read, a law that fails (the log says so). An event whose anchor is gone holds nothing.

It cannot know what your own tables say, nor what a motion law of yours looks at. For these, any mod may answer the one question
asked for the whole sector, after `SectorFiller.mayReclaim`:

```java
@SubscribeEvent
public static void keep(SectorReclaimEvent event) {
    if (event.objects().stream().anyMatch(object -> claims.contains(object.id()))) {
        event.setCanceled(true);   // everything stays; asked again at the next search
    }
}
```

**Forgetting an object.** Drop what you keep about a free object in `ObjectRemovedEvent`: it comes once for each object, whatever
took it away (`cause()`: a mod, its lifetime, its sector), once it is really gone. `ObjectRemoveEvent` comes before, may still
be cancelled by another mod, and is not sent for a sector taken back.

**Keeping a place active with nobody there.** A hold follows a thing, whatever the radius:

```java
SectorHold hold = space.sectors().hold(Ref.vessel(probe), 2_000, SectorPriority.EVENTS);
hold.close();
```

It lives in memory: take it again when the server starts. `space.sectors().active()` and `SectorStateEvent` tell a mod where
it is worth working. `/space sector info` describes the sector you are in, `/space stats` counts them. The settings are the
`sectors.*` ones in `CONFIGURATION.md`. Nothing is watched and nothing is written until a mod declares a filler, takes a hold
or asks which sectors are active.

## What meets what: collisions and approaches (Java)

Nothing meets anything until a mod says so. The type of a thing says what it is made of (`physics`), or any mod does for it
with a `PhysicalProfileRule`: a **shape**, a mass, and the **layers** it meets.

```java
/** In your VesselType. The hull meets planets, other vessels, and whatever a mod calls a rock. */
@Override
public PhysicalProfile physics(Vessel vessel) {
    return PhysicalProfile.builder().shape(SpaceShapes.box(new Vec3d(5, 3, 20))).mass(80_000)
            .hits(Ref.BODY, Ref.VESSEL, new Id("mymod", "rock")).build();
}
```

```java
/** What a meeting does. Without any rule, a CollisionEvent is sent and the two things go through each other. */
public final class Hulls implements CollisionRule {
    public Id id() { return new Id("mymod", "hulls"); }

    public int priority() { return 0; }

    public Optional<CollisionResponse> respond(CollisionEvent hit) {
        if (hit.speed() < 200) {
            return Optional.of(CollisionResponse.bounce(0.3));
        }
        return Optional.of(CollisionResponse.builder().interrupt(hit.first()).interrupt(hit.second()).bounce(0).build());
    }
}
```

```java
event.collisionRule(new Hulls());   // RegisterSpaceEvent
```

- **Who meets whom.** One of the two is enough: it has a shape, and meets a layer of the other. The kind of a thing
  (`Ref.BODY`, `Ref.VESSEL`, `Ref.OBJECT`, `Ref.REGION`, `Ref.ZONE`) is always one of its layers; the others are yours
  (`layers(...)`). A thing without a shape is the ball its type gives, or a point. A body is always a ball.
- **Nothing is missed.** The whole way is looked at, not only where things are at each tick: one that crosses 50 km in a tick
  meets the 20 m on its way. Time sped up included. A look that must wait (`collisions.*` and `sectors.nanosPerTick`) covers
  what it missed: `CollisionEvent.time()` is always the real moment. An object or a region whose lifetime ends is judged to its
  end, and what it met is told while it still exists. `SpaceService.setTime` first judges all that waits, whatever the limits
  (that call may be long on a busy server), and it is told at the end of the tick, with its real moment. Only two things are
  lost: what a thing **you remove**, or let a sector take back, had met since its last look (`collisions.idleTicks` where
  nobody is), and what was still waiting when the server stops.
- **Nothing is invented.** A jump is not a way: time that is set, a thing a mod puts elsewhere, a body that leaves its orbit, a
  batch of writes that is given up. What is made or put against something has not met it.
- **Once each.** Two surfaces 1 mm from each other touch (so what bounces in a room travels 2 mm less than its width each time),
  and the same two meet again after they have been apart, by 1 cm (more very far from the middle of a system, where a position
  is less exact: 10 cm at a thousand million kilometres). A hollow shape is met by each of its walls, 16 times per step at most:
  the last one is then `coarse`. Two craft that have a body at the same place of the same world are left to AxionEngine
  (`Source.AXION`), all the others are seen by the engine (`Source.ENGINE`), never both.
- **Never with what holds it.** Things attached to each other (parked, landed, docked, an object anchored to a vessel) do not
  meet, nor does a vessel on a trip meet what it leaves and where it goes.
- **The answer counts from the moment of the meeting**, even when it is told later: a thing that bounces has already gone back,
  and what it meets on its new way is told next. `bounce` shares the push according to the two masses; when the mass of a thing
  that can move is unknown nothing bounces, so give a mass or the velocities. What will not move sends everything back, whatever
  its mass: a body, a region, a zone, a vessel that is parked or that its mod drives, one whose body is not loaded.
- **The last word on where a thing is belongs to whoever wrote it last.** If its way has changed between the meeting and the
  moment it is told (your mod hooked it to something, another answer sent it elsewhere), `CollisionEvent.late()` is true and the
  answer leaves that thing alone; a `bounce` is then given up for both. The event is still told, and what you do yourself is done.
  A craft in flight does not go back: it is pushed from where it is now, and what it had already met by then is told as late.
  A touch that AxionEngine sees is told one tick after: if you call `setVelocity` on that craft at every tick, it is always late,
  so act on it yourself, in the event.
- **The first rule that answers is obeyed**, from the greatest priority; `CollisionResponse.pass()` is an answer. Cancelling
  `CollisionEvent` asks none. A listener or a rule may do anything, remove one of the two included.
- `space.spatial().setVelocity(ref, velocity)` gives a velocity to a vessel that is free or in flight, or to an object.

**What comes near.** `proximity(radius, kinds)` in the profile, or a watch for a mod that did not make the thing:

```java
ProximityWatch watch = space.spatial().watch(Ref.region(station), 5_000, Set.of(Ref.VESSEL));
// a ProximityEvent each time one comes within 5 km of its surface, and each time one leaves
watch.close();
```

It lives in memory: ask again when the server starts. What is already there comes in at once. The settings are
`proximity.exitMargin` and the `collisions.*` ones in `CONFIGURATION.md`. As long as nobody gives a layer to meet, a proximity
or a watch, nothing is searched and AxionEngine is not listened to.

**What it does not see, or not for you.**
- During a step (a tick, or `collisions.maxStepSeconds` when time is sped up) a thing goes in a straight line, and is turned the
  way it is at the end of the step.
- A thing that leaves a hollow shape and comes back in it within one step, for less than a sixteenth of that step, may be taken
  for one that never left: the second meeting is then not told.
- A thing you place every few ticks is seen going straight from one place to the next during the last tick, not since you placed
  it before. Against something that moves, the moment it is said to have met it is then only about right.
- Two things of different systems never meet: no distance exists between them.
- A thing you put somewhere yourself was carried there, or put there at once: only you know. Say it, with
  `VesselService.drive(id, pose, Displacement.WAY)` or `ObjectService.move(id, anchor, Displacement.WAY)`: it then met what was
  between its two places, and `Displacement.JUMP` says the opposite. When you do not say it, an object has jumped, and a vessel
  you drive (or whose `VesselBody` you provide) has made a way if the velocities of its two poses lead about there. How far off
  they may be is `collisions.pathTolerance`; seen from the body it is near, so the speed of a planet does not count. For a thing
  that moves for long, a law of motion (`linear`, `kepler`, yours) or `setVelocity` is lighter than a write at each tick.
- One that bounces more than `collisions.maxBounces` times in a single look (20) goes on from the last one, from now: it loses the
  time it was late, never its place. So does one whose next bounce comes too soon for the clock to count.
- A vessel that has landed meets nothing: the world it stands in does that.
- The speed of a meeting seen by AxionEngine is in metres per real second, the one of the engine in metres per second of the
  universe: they differ while time is sped up.
- What must stay at rest on another after a meeting is for the rule to attach (`attach`): a bounce at zero only stops the
  approach, and the pull of a body starts it again.
- A craft embodied in a world is not stopped by such a meeting, only pushed: see AxionEngine in "Limits".

## Points, hits, destruction and debris (Java)

Nothing has any point until a mod gives it some: until then a hit answers `NO_INTEGRITY`, and nothing is written, looked at or
sent. Points belong to **components** you name; the engine gives no meaning to the names, nor to the kinds of damage.

```java
/** In your VesselType, or for the things of another mod in a PhysicalProfileRule. */
@Override
public PhysicalProfile physics(Vessel vessel) {
    return PhysicalProfile.builder().integrity(IntegrityLayout.builder()
            .component("shield", 200).absorbsFirst().regenerates(10, 5)   // 10 points a second, 5 s after the last hit
            .component("hull", 500).vital()
            .component("engine", 80)
            .build()).build();
}
```

```java
DamageReport report = space.integrity().damage(DamageRequest.builder(Ref.vessel(id), new Id("mymod", "laser"))
        .points(120).component("engine").build());       // or joules(...): damage.pointsPerMegajoule turns them into points
report.component("engine").ifPresent(engine -> LOGGER.info("{} points left", engine.left()));
```

```java
/** What is destroyed leaves two pieces, thrown on each side. */
public final class Scraps implements DestructionRule {
    public Id id() { return new Id("mymod", "scraps"); }

    public Optional<Destruction> decide(DestructionContext hit) {
        Id scrap = new Id("mymod", "scrap");             // an ObjectType of yours
        return hit.usual().map(usual -> usual.leaving(new Debris(scrap, new Vec3d(3, 0, 0), new Vec3d(5, 0, 0)),
                new Debris(scrap, new Vec3d(-3, 0, 0), new Vec3d(-5, 0, 0))));
    }
}
```

```java
event.destructionRule(new Scraps());   // RegisterSpaceEvent; event.damageRule(...) for armours and weaknesses
```

- **Where the points go.** First to the components that absorb this kind, in the order you declared them; what is left, to the
  component the hit names, and what it does not have is lost. Without a name, to the first one that is not broken, then to the
  next. A component that only absorbs other kinds is hit only when it is named. The report says who took what.
- **In which order.** The `DamageRule`s (smallest priority first, the last has the last word), `damage.multiplier`,
  `SpaceDamageEvent` (cancelable), the points, `ComponentBrokenEvent`, then the destruction. For a hit given in a batch of
  writes, and a meeting always is one, by a listener of `ComponentBrokenEvent` or `SpaceDestroyedEvent`, or in the middle of
  another hit, `ComponentBrokenEvent` comes **after** the destruction: to save a thing, answer with a `DestructionRule`, which is
  asked in time everywhere.
- **Destroyed** means that all the vital components are at zero. A vessel then becomes a wreck (`VesselService.repair` raises
  it, and fills its vital components that had none left), an object disappears, and a region, a zone or a body stays: it is for
  you to break its blocks, or not. A `DestructionRule` decides otherwise (the greatest priority is asked first), even for a
  thing that still has points. `SpaceDestructionEvent` is cancelable and comes before anything is done; if it is cancelled, or
  if a rule answers `KEEP`, the thing stays at zero and the question comes back with the next hit only. Giving points back while
  it is sent does not save the thing: cancel it too.
- **Before and after.** `SpaceDestructionEvent` asks. `SpaceDestroyedEvent` tells, once it is done for good: the hit and its
  source, where the thing was, and the identifiers of the debris that were really made. Use it to count a kill, give a reward or
  play an explosion. It cannot be cancelled, and is never sent for a destruction that was given up.
- **A blast, a chain of explosions**: hit the neighbours from a listener of `SpaceDestroyedEvent`. The events of what you set off
  come one after the other, once everybody has heard the current one and the first hit is over: a blast that reaches two hundred
  things and a chain of a thousand mines both go to their end. Only `ComponentBrokenEvent` and `SpaceDestroyedEvent` are told this
  way.
- **All or nothing.** The end of the thing, its debris and its points are one batch of writes. If it is given up, nothing of the
  world was touched: the crew is still aboard and the body is there. So inside a batch of yours, `VesselService.remove`, `wreck`
  and `repair` only write; the crew steps down, and bodies come and go, once the batch is done. Debris are free objects of a type
  you declare: they start where the thing is, with its velocity plus yours, in its axes. `damage.maxDebris` limits them. One that
  cannot be made (refused, unknown type, or a type that throws) is left out, and the others are made.
- **Points come back in universe time**, faster when it is sped up, without anything written or sent: `of(...)` and the views of
  the client compute them. `repair`, `set` and `reset` change them at once, without any event.
- **A layout that changes** (a workshop that recharges faster, a stronger hull) counts from the moment the engine learns of it:
  what came back before is kept as it was. Tell it with `space.spatial().refresh(thing)` when nothing else of the thing changed;
  writing its data is enough otherwise, and after an update of your mod, starting the server is. A component whose maximum
  changes keeps the share of its points it has then. One that is not in the layout takes nothing back until it is there again.
- **A rule or a listener may do anything**: hit, repair or remove this thing or another. What it asks is done at once, and the
  hit that was going on reads the thing again. Hits given by a rule, or by a listener of any event but `ComponentBrokenEvent` and
  `SpaceDestroyedEvent` (`SpaceDamageEvent`, `SpaceDestructionEvent`, `ObjectRemoveEvent`, `ObjectRemovedEvent`,
  `VesselBodyLostEvent` and `VesselType.bodyLost`, `VesselLeaveEvent`), are inside that one, and use up the stack of Java:
  `damage.maxDepth` (64) go on inside one another at most. `damage.maxChain` (10 000) limits all the hits one sets off, so that
  two mods that answer each other end. A hit past either answers `CANCELLED`, and the log says which.
- **A meeting hurts if your `CollisionRule` says so**: `CollisionResponse.builder().damage(request)`.
- **Components that are parts of the craft.** `.component("hull", 500).axionPart("coque")` ties a component to a part that the
  AxionEngine definition of the craft declares. While the craft is in a world, **the part is the truth**: what AxionEngine takes
  from it (a crash, a shot, an impact) is taken from the component, and what the engine takes, repairs, sets or recharges is put
  on the part. Out of any world, or without AxionEngine, the points of the engine count alone, and the next craft is given them.
  A part is a share from 0 to 1, a component has points: 0.5 on a hull of 500 is 250 points.
- **When.** The parts are read every `damage.axion.sampleTicks` ticks, and whenever somebody asks for the points of the vessel or
  changes them. What a part lost by itself is told at the next tick: a hit of kind `DamageRequest.PARTS` in
  `ComponentBrokenEvent` and in the destruction that may follow, **without** `DamageRule` nor `SpaceDamageEvent`, since it is
  already done. So a craft whose vital parts are all at zero becomes a wreck, and your `DestructionRule` is asked.
- **A hit is never counted twice.** A meteor gives its energy once: to the craft, as an impact on the part it touched, if that part is tied
  to a component; to the points of the engine if not. With a tied part, how many points go follows `damage.energy_per_health_point` of
  AxionEngine and its definition, not ours; `setDamagePoints` scales the energy of the impact in proportion.
- **Your own bodies** do the same with `PilotableBody.parts`, `setPart`, `impact` and `raycast`. All of them answer "no" by
  default, and the points of the engine then count alone.
- **A limit.** Setting the health of a part in the same tick as an impact erases that impact in AxionEngine: the engine waits for the
  next ticks before it puts anything on a part that has just been struck, but a mod that repairs at that very tick wins.
- **Your mod is removed, or a component is**: what is written of it is kept as it is, and counts again when it comes back.
- **What players see.** `VesselView`, `ObjectView` and `RegionView.integrity()`, if the thing is sent to them and no
  `VisibilityFilter` hides the field `INTEGRITY` of it (`thingField`, and `vesselField` for a vessel). `VisibilityFilter.thing`
  hides a whole thing. The points of a zone or of a body stay on the server.

`/space integrity <vessel|object|region|zone|body> <id> [damage|repair|reset]` (level 3) reads and changes them. The settings
are the `damage.*` ones in `CONFIGURATION.md`.

## A procedural universe

The galaxy is cut into **cells** (cubes of `procedural.cellLightYears`). A `SystemGenerator` that your mod declares
(`RegisterSpaceEvent.systemGenerator`) makes systems and bodies of a cell. It **serves** new cells if the setting
`procedural.generator` names it (a list, separated by commas) or if it says `automatic()`; every serving generator adds its
own systems to each cell. `procedural.excludedGenerators` switches one off. With none serving, nothing happens. Your mod can
also realize cells with a generator it names, serving or not: `space.procedural().realize(generator, position, radius)`.

```java
public final class Stars implements SystemGenerator {
    public Id id() { return new Id("mymod", "stars"); }
    public int dataVersion() { return 1; }

    public List<Generated> generate(GenerationContext context) {
        SplittableRandom random = context.random();              // starts from the seed of the cell
        Id system = context.id("system"), star = context.id("star");   // mymod:gen/<cell>/system, ...
        GalacticPos at = new GalacticPos(context.origin().x() + random.nextDouble() * context.cellLightYears(), ...);
        return List.of(new Generated(StarSystem.builder(system).position(at).build(),
                List.of(Body.builder(star).system(system).radius(7e8).luminosity(1).build())));
    }
}
```

**Identifiers.** `context.id(name)` gives `<namespace of the generator>:<idRoot()>/<cell>/<name>`, `gen` unless the
generator overrides `idRoot()`. Two generators of one mod that serve together must give different roots; on two identical
ids only the first is kept (logged). Never change a root afterwards.

**A generator is a pure function.** The same cell gives the same systems on every machine, in any order. It reads neither
the clock nor the world, and draws random numbers only from `context.random()`. That is what lets the engine **not save**
the bodies: the seed of the universe and the list of realized cells are enough to make them again at every start. A
generator that throws loses that one cell (logged, the game goes on).

**Realizing cells.** The engine realizes `procedural.autoRadius` cells around each player's system and each destination of
a vehicle, and your mod can ask for more: `space.procedural().realize(position, radius)` returns a future of the number of
cells newly made. Work is spread: at most `procedural.cellsPerTick` cells per tick, and **one** `UniverseChangedEvent` (one
universe rebuild) per tick that made any. `cellsPerTick` and `maxCells` count generations of a cell and cells: a cell with
three generators takes three turns but counts once against `maxCells`. A listener of `ProceduralRealizeEvent` (published once
per cell and generator) may cancel it (not retried until the next start). A cell made by a generator that no longer serves is
not made again by the engine.

**Generated bodies are the lowest layer**: procedural, then code, then data pack, then what is changed during play. A data
pack or `BodyService.put` that uses the same id wins over the generator.

**Materialization.** A body somebody uses stops following the generator: when a vehicle is bound for it, parked or flying
around it, a region or an object is anchored to it, or you call `ProceduralService.materialize(id)`, the body (with its
generated parents and system) is copied into the saved world. A new `dataVersion()` of your generator then changes only
the bodies nobody has used yet. Check `ProceduralService.generated(id)` to know which is which.

**Removing the mod.** The realized cells, and the bodies already materialized, stay in the world. The bodies nobody used
are gone until the generator is back. Data written under another generator or version is never rewritten.

## Worlds of surfaces, on demand

Surfaces of the bodies a data pack declares need their dimension to exist at start. With `template` (or `provider`) the
dimension does not: the engine creates the world the first time somebody needs it, and unloads it when it is idle.

```json
{ "format": 1, "radius": 2000, "parent": "mymod:home",
  "surfaces": [{ "dimension": "mymod:rock_1", "entry_y": 120, "exit_y": 400, "arrival": [0, 0],
                 "template": "mymod:rocky", "seed": 7, "clock": { "law": "eriniumspace:body_rotation" } }] }
```

Here `data/mymod/dimension/rocky.json` is an ordinary dimension (type and generator); two bodies naming it get two worlds
with two seeds, hence two terrains. The key of a created world is the `dimension` of the surface.

Ask the engine from Java with `SpaceApi.require(server).surfaces()`:

| Call | What it does |
|---|---|
| `state(body, surface)` | `SurfaceState(lifecycle, loaded, unloadable)`; `lifecycle` is `GENERABLE` (nothing made yet), `GENERATED` (made, nobody changed it) or `MODIFIED` |
| `prepare(body, surface)` | creates the world, or reopens it; a future that completes at the end of the tick. A generated body of a procedural universe is materialized first |
| `unload(body, surface)` | unloads now if nothing holds the world; `false` otherwise |
| `markModified(body, surface)` | the surface is `MODIFIED` from now on: the engine will not remove nor regenerate it |

A player placing or breaking a block inside the box of a surface marks it `MODIFIED` by itself (a block set by code does not).
A `MODIFIED` world is never removed nor regenerated by the engine, but it **is** unloaded when idle, like any other, and
comes back with its blocks. The first change is written to disk before the call returns. `DimensionService.remove` is an
explicit request and still works on it (the folder is set aside, not erased); the surface is then `GENERABLE` again.

**Your own world maker.** Declare a `SurfaceProvider` with `RegisterSpaceEvent.surfaceProvider` and name it in `provider`:
`plan(server, body, surface, seed)` returns a `SurfacePlan(stem, clock, weather)`: the type of dimension and generator to use
(the type must be one the server already knows, clients do not learn new ones during play) and optionally laws. The engine
creates the world from it; the provider creates nothing. It runs on the server thread, must give the same plan for the same
body, surface and seed, and may throw: the preparation then fails with `unreachable` and nothing is left behind. **A mod that
is removed:** a surface that has no world yet stays `GENERABLE` and preparing it fails with a message naming the missing
provider; a world already made reopens without calling the provider again, with its blocks.

**What the engine decides by itself, and for which worlds.** Only worlds of surfaces that name a `template` or a `provider`
are unloaded when idle, evicted at `dimensions.maxLoaded` (`surfaces.evictWhenFull`) or, if the server turned
`surfaces.reclaimUnvisited` on, removed at `dimensions.maxCreated` when nobody ever visited or changed them. A world you created
yourself with `DimensionService.create` for a surface that has neither is yours: the engine unloads it only if you call
`SurfaceService.unload`. `SurfaceService.unload` is judged when called and again at the end of the tick; `prepare` of the same
surface in that tick wins and the unload future completes `false`. A player who disconnected in an unloaded world, or whose
bed is in one, finds it reopened; do not assume a world you saw unloaded stays so. The ceilings and the other settings are in
CONFIGURATION.md.

**What this does not do.** It does not change a world after it is made (a changed `template` or `seed` in the definition
does not touch an existing world). It does not unload a world that holds chunk holds, a player, a craft, a vehicle or a
running construction job: release them first. It removes a world only as said above, never one that is `MODIFIED` or
visited: remove one yourself with `DimensionService.remove`.

## Limits

Only what Minecraft or AxionEngine do not allow. Everything else the engine leaves to you, through a setting or the API.

**Minecraft and Forge.**
- A new dimension type, biome or damage type cannot be created during play: those registries are sent to a client when it
  connects. A created world reuses a type and biomes declared in advance; its terrain is free.
- A created world is not in the `LEVEL_STEM` registry, which is frozen and written into `level.dat`: code that walks that
  registry does not see it (`DimensionService.all()` and `stem(key)` do). The type of a world cannot change while it is
  loaded (`unload`, `setStem`, `load` does it).
- A client shows one difficulty, the server's. A client that was already connected does not suggest, in its commands, a
  world created since.
- Gravity has a strength and a sign, not a direction: players and entities only fall up or down, and nobody walks on the
  side of a round body.
- A client shows one world at a time; a world is at most 4064 blocks tall and about 60 million wide.
- Nothing runs while the server is stopped.
- Pipes and conveyors of other mods take from an inventory through capabilities, with no event: no one can tell who is
  taking, so a region cannot hold them back. A mod that moves things asks first (`RegionService.mayChange`).
- Forge announces the damage of living entities only. A region also protects the non-living ones that ask Minecraft
  whether they are invulnerable; an entity of a mod that never asks is destroyed by its own code, which nothing sees.
- A removed mod or pack takes its dimension types with it: a world made from them no longer loads (see below).

**AxionEngine** (each is a request in `BESOINS-AXIONENGINE.md`; the engine will use it when it ships).
- A craft cannot be captured nor copied (M10): a construction capture, placement or move refuses a zone that holds one.
  AxionEngine does not say how big a craft is: only a craft whose entity is in the zone is seen.
- Nothing damages a craft from outside (M6): a meteor gives it an impulse, and the hit events are yours.
- The air a craft feels is given to AxionEngine as fixed boxes and spheres, at most 64 per world for all mods, with one
  exponential profile of altitude (D12, D13, D17): a moving or free-shaped zone is approximated, and the air of regions and
  of zones attached to a craft or a point of space does not reach craft. Their gravity does, with
  `environment.axion.localGravity`.
- A vehicle controller reads a zero gravity where the engine pulls the craft itself (near a body in a flight world, or
  under `localGravity`) (D11): the craft falls, its controller does not know it. A mod that wants a craft to hover takes
  the pull away (`radialGravityRule`, "Deciding the pull of one craft").
- A detach by a player's gesture cannot be refused with `VesselUndockEvent`: AxionEngine does not say which socket before
  it happens (D6). The right to command the vessel is checked; a mod that wants more registers its own AxionEngine
  `InteractionListener`.
- Another mod that sets AxionEngine's environment of a world replaces what was there, the engine's gravity included,
  until the next pass (D15).
- A craft does not stop on a shape a mod declares and that has no block nor body (an object, a station seen from space, a
  body): AxionEngine has no such shape yet (S8). It goes on for a tick, then `CollisionResponse` gives it its bounce. Two
  craft in the same place of a world stop each other for real.
- Walking around inside a large craft in motion is AxionEngine's M13. What stands on a craft is carried.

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
