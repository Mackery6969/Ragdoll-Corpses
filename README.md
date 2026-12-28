# Ragdoll Corpses

A NeoForge 1.21.1 add-on that joins [Corpse](https://modrinth.com/mod/corpse) and
[Sable: Ragdoll Corpse](https://modrinth.com/mod/sable-ragdoll-corpse). When you die, your body stays in
the world as a physics ragdoll, and Corpse looks after your items.

- Press U to see your death history, as in Corpse.
- Right-click any part of the ragdoll to open the Corpse inventory and take the items back.
- The ragdoll wears your equipment until somebody takes it.
- Dying while you are already ragdolled keeps that ragdoll.
- After a while the ragdoll turns into a skeleton. Corpse's own timer decides when (one hour by default).
- If the ragdoll is lost, for example in the void, a normal corpse with the items takes its place.

## Install

Put this mod in the `mods` folder of both the client and the server, together with:

- [Corpse](https://modrinth.com/mod/corpse) for 1.21.1
- [Sable: Ragdoll Corpse](https://modrinth.com/mod/sable-ragdoll-corpse) 0.4.x
- [Sable Ragdolls](https://modrinth.com/mod/sable-ragdolls) 0.8.1 or a later 0.8.x
- [Sable](https://modrinth.com/mod/sable)

## Settings

There are no extra settings. Corpse's server config still controls the skeleton timer
(`corpse.skeleton_time`), who may open a body (`corpse.access`), when empty bodies disappear
(`corpse.despawn`), and whether equipment is shown (`corpse.show_equipment`).

Leave `corpseLifetimeMinutes` in the config of Sable: Ragdoll Corpse at 0. Any other value removes only
the ragdoll, and a normal corpse with the items takes its place. Its `/ragdollcorpse` commands don't see
the items either, because Corpse has them.

## Build and test

```
./gradlew build
./gradlew runGameTestServer
./gradlew runClientCheck
```

The second command starts a real server and runs the tests in `src/gametest`. The third plays through a death in
a real client and saves pictures to `run/screenshots`. GitHub runs all three on every push and keeps the mod's jar
and the pictures with the run.
