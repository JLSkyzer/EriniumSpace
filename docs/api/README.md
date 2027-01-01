# The API, package by package

A mod declares its content with `RegisterSpaceEvent` (mod bus) and then acts through `SpaceApi` on the server and
`SpaceClientApi` on the client. The example mod (`space-example`) uses nothing else: `checkPublicApiOnly` fails its build
otherwise. Class names below are under `fr.eriniumgroup.space.example`.

## Threads and errors, for every package

- Server services are used from the server thread; elsewhere they throw `IllegalStateException`. Only the snapshot
  returned by `SpaceService.universe()` may be read from any thread.
- Client services are used from the client thread. Nothing under `api.client` may be loaded by a dedicated server.
- `SpaceApi.require(server)` throws `IllegalStateException` when the space is off (disabled, dormant or unreadable
  data); `SpaceApi.get` returns an empty value instead.
- A refusal by the engine or by another mod's event is a `SpaceRefusedException` carrying a reason id. A wrong argument
  is an `IllegalArgumentException`.
- What the engine does on its own (spontaneous events, leaving an atmosphere) is simply not done when an event is
  cancelled; nothing is thrown.
- An exception thrown by a rule of yours (visibility, protection, confinement) is logged and counts as a refusal.

## Packages

| Package | What it is for | Used by the example in |
|---|---|---|
| `api` | Entry points, registration, `SpaceService` | `common.Declarations`, `server.Game`, `skiff.Skiffs` |
| `api.bodies` | Add, change and remove bodies and systems, typed components on them | `common.AsteroidField`, `common.Looks`, `server.Commands` (moonlets) |
| `api.client` | What this client knows, travel requests, passage veils | `client.ExampleSky`, `client.MapScreen`, `client.AtmosphereVeil`, `client.SkiffHud` |
| `api.clock` | The rule for universe time when a server resumes | `ShapeCheck` (compile check only) |
| `api.damage` | Points per component, hits, repairs, destruction and debris, all decided by mods (`IntegrityService`, `IntegrityLayout`, `DamageRule`, `DestructionRule`); `SpaceDestructionEvent` asks before, `SpaceDestroyedEvent` tells after | gametests (`IntegrityGameTests`) |
| `api.dimensions` | The day, the weather and the seed of each world, and worlds created during play (create, unload, load, remove, at the end of the tick): `LevelClock`, `LevelWeather`, `DimensionService` | `ShapeCheck` |
| `api.environment` | Gravity, air, temperature, radiation at any block or point (`EnvironmentService`, `EnvironmentProvider`, the data of a body `BodyEnvironment`), sealed volumes and their own values (`VolumeService`, `AirtightRule`, `VolumeEvent`) | gametests (`EnvironmentGameTests`, `VolumeGameTests`) |
| `api.event` | Forge events of the engine, cancelable before anything changes; `ObjectRemovedEvent` tells afterwards | `server.Shuttles`, `server.Areas`, `server.Events` |
| `api.objects` | Free objects in space: debris, probes | `server.Commands` (probes) |
| `api.ownership` | Who owns vehicles, objects and regions, and what each may do | `server.Areas`, `server.Shuttles` |
| `api.regions` | Protected boxes with rules and, for some, a place in space | `server.Stations`, `server.Sites`, `server.Areas` |
| `api.scheduling` | Saved tasks at universe time. Declared, not provided yet (lot 6) | `ShapeCheck` |
| `api.sectors` | The cubes space is cut into around every body: which are active near someone (`SectorService`, `SectorHold`, `SectorStateEvent`), what a mod puts in them the first time someone comes (`SectorFiller`), and the question asked before it is taken back (`SectorReclaimEvent`) | gametests (`SectorGameTests`) |
| `api.spaceevents` | What happens in the universe: comet, storm, wreck | `server.Events`, `server.Sites` |
| `api.spatial` | Searching space: everything in a ball, a box or along a line, the nearest thing, what blocks a line (`SpatialService`, `SpatialQuery`); what a thing is made of (`PhysicalProfile`, given by its type or changed by a `PhysicalProfileRule`); what meets what and what comes near (`CollisionRule`, `CollisionResponse`, `ProximityWatch`), giving a velocity, and saying whether a thing a mod puts somewhere was carried there or not (`Displacement`) | gametests (`SpatialGameTests`, `CollisionGameTests`) |
| `api.storage` | Tables for a mod's data, saved with the engine's guarantees | gametests (`ApiGameTests`), `ShapeCheck` |
| `api.transit` | Changing world without a visible jump, and where a player looks at space from | `server.Shuttles`, `server.Deck` |
| `api.vessels` | Vehicles: data that exists and travels without any loaded chunk, and their bodies, seats and crews in a world; the craft nobody leads any more (`VesselService.leftBodies`) | `server.Shuttles`, `server.Places`, `skiff.Skiffs` (type, energy, dock), `skiff.Autopilot` |
| `api.zones` | Volumes of space with an effect: `ZoneService`, zone types and shapes, enter and leave events | gametests (`ZoneGameTests`) |

The values these services exchange live in `core.bodies`, `core.coordinates`, `core.environment`, `core.motion`,
`core.orbits`, `core.spatial`, `core.vessels`, `core` and three storage types; they are immutable and part of the API jar.
(`core.environment` also holds the pure environment laws the engine applies; the chain of layers in it is how the engine
puts them together, mods change the environment with an `EnvironmentProvider`.)
