# Frieren — The Ancient Mage

A Fabric boss mod for **Minecraft Java 1.21.11**.

## First milestone

- A persistent 5,000 HP Frieren boss using Minecraft's native player model and a custom 64×64 skin texture.
- Purple boss health bar.
- Three server-side combat behaviours: Zoltraak beam, area destructive magic, and defensive magic.
- Teleport repositioning and three health-based combat phases.
- Operator commands: `/frieren spawn` and `/frieren despawn`.
- No terrain damage in this initial milestone: the magic is dangerous to players without permanently wrecking their world.

## Requirements

- Minecraft Java 1.21.11
- Fabric Loader 0.19.4 or newer
- Fabric API 0.141.4+1.21.11 or newer
- Java 21

## Build

Run `gradle build`. The remapped mod JAR is written to `build/libs/`.

## Spawn

As an operator, run:

```mcfunction
/frieren spawn
```

To remove Frieren bosses in a 256-block radius around the command source:

```mcfunction
/frieren despawn
```

You can also use the vanilla summon command: `/summon frieren:frieren`.
