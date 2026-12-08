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

    public static final SoundEvent VOLLZANBEL = register("vollzanbel");
    public static final SoundEvent JUDRADJIM = register("judradjim");
    public static final SoundEvent JILWER = register("jilwer");
    public static final SoundEvent METEOR_RAIN = register("meteor_rain");
    public static final SoundEvent GRAVITY_MAGIC = register("gravity_magic");
    public static final SoundEvent ANCIENT_MAGIC = register("ancient_magic");

    public static final SoundEvent FERN_RAPID_ZOLTRAAK = register("fern_rapid_zoltraak");
    public static final SoundEvent FERN_ZOLTRAAK_RAIN = register("fern_zoltraak_rain");
    public static final SoundEvent FERN_BARRIER = register("fern_barrier");
    public static final SoundEvent FERN_MANA_STEP = register("fern_mana_step");
    public static final SoundEvent FERN_POINT_BLANK = register("fern_point_blank");
    public static final SoundEvent FERN_TARGET_LOCK = register("fern_target_lock");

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
