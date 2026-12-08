package dev.azoolotl.frieren.sound;

import dev.azoolotl.frieren.FrierenMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** Custom sound events backed by the user's supplied Frieren SFX pack. */
public final class ModSounds {
    public static final SoundEvent ZOLTRAAK = register("zoltraak");
    public static final SoundEvent BLACKHOLE = register("blackhole");
    public static final SoundEvent GOLEM_SUMMON = register("golem_summon");
    public static final SoundEvent MAGICAL_PULL_EXPLOSION = register("magical_pull_explosion");
    public static final SoundEvent MAGIC_HIT_1 = register("magic_hit_1");
    public static final SoundEvent MAGIC_HIT_2 = register("magic_hit_2");
    public static final SoundEvent MAGIC_HIT_3 = register("magic_hit_3");
    public static final SoundEvent MAGIC_HIT_4 = register("magic_hit_4");

    private static SoundEvent register(String path) {
        Identifier id = FrierenMod.id(path);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    private ModSounds() {
    }

    public static void initialize() {
        // Forces static registration before the boss can play its sounds.
    }
}
