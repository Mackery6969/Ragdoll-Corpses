# Ragdoll Corpses

A NeoForge 1.21.1 add-on that joins [Corpse](https://modrinth.com/mod/corpse) and
[Sable Ragdolls](https://modrinth.com/mod/sable-ragdolls). When you die, your body stays in the world
as a physics ragdoll that holds your items.

- Right-click any part of the ragdoll to open the Corpse inventory and take the items back.
- The ragdoll wears your equipment until somebody takes it.
- Dying while you are already ragdolled keeps that ragdoll.
- After a while the ragdoll turns into a skeleton. Corpse's own timer decides when (one hour by default).
- If the ragdoll is lost, for example in the void, a normal corpse with the items takes its place.

## Install

Put this mod in the `mods` folder of both the client and the server, together with:

- [Corpse](https://modrinth.com/mod/corpse) for 1.21.1
- [Sable Ragdolls](https://modrinth.com/mod/sable-ragdolls) 0.8.x
- [Sable](https://modrinth.com/mod/sable)

## Settings

There are no extra settings. Corpse's server config still controls the skeleton timer
(`corpse.skeleton_time`), who may open a body (`corpse.access`), when empty bodies disappear
(`corpse.despawn`), and whether equipment is shown (`corpse.show_equipment`).

## Build and test

```
./gradlew build
./gradlew runGameTestServer
```

The second command starts a real server and runs the tests in `src/gametest`.
