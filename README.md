# Frieren — The Ancient Mage

A Fabric boss mod for **Minecraft Java 1.21.11**.

## Version 0.2.1

- Persistent 5,000 HP Frieren boss using Minecraft's native player geometry and a custom 64×64 skin.
- Purple boss bar and three health-based combat phases.
- Zoltraak direct beam and a three-lane Zoltraak barrage.
- Destructive area magic with strong knockback.
- Binding magic that slows and weakens nearby players.
- Defensive magic with Resistance, Regeneration and Absorption.
- Phase III Unsealed Mana shockwave.
- Mage-range teleport repositioning instead of constantly rushing into melee range.
- Server-authoritative combat and multiplayer-safe player targeting.
- Operator commands: `/frieren spawn` and `/frieren despawn`.

## Requirements

- Minecraft Java 1.21.11
- Fabric Loader 0.19.4 or newer
- Fabric API 0.141.4+1.21.11 or newer
- Java 21

## Build

Run `gradle build`. The remapped mod JAR is written to `build/libs/`.

## Spawn

```mcfunction
/frieren spawn
```

## Despawn

Removes Frieren bosses within a 256-block radius of the command source:

```mcfunction
/frieren despawn
```

**World safety:** These attacks damage and knock back entities but do not destroy placed blocks in this milestone.
