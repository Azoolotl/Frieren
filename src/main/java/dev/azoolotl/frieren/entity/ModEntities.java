package dev.azoolotl.frieren.entity;

import dev.azoolotl.frieren.FrierenMod;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
    private static final ResourceKey<EntityType<?>> FRIEREN_KEY = ResourceKey.create(
            Registries.ENTITY_TYPE, FrierenMod.id("frieren"));
    private static final ResourceKey<EntityType<?>> FERN_KEY = ResourceKey.create(
            Registries.ENTITY_TYPE, FrierenMod.id("fern"));

    public static final EntityType<FrierenEntity> FRIEREN = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            FRIEREN_KEY,
            EntityType.Builder.<FrierenEntity>of(FrierenEntity::new, MobCategory.MONSTER)
                    .sized(0.62F, 1.95F)
                    .clientTrackingRange(12)
                    .build(FRIEREN_KEY)
    );

    public static final EntityType<FernEntity> FERN = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            FERN_KEY,
            EntityType.Builder.<FernEntity>of(FernEntity::new, MobCategory.MONSTER)
                    .sized(0.58F, 1.90F)
                    .clientTrackingRange(12)
                    .build(FERN_KEY)
    );

    private ModEntities() {
    }

    public static void initialize() {
        FabricDefaultAttributeRegistry.register(FRIEREN, FrierenEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(FERN, FernEntity.createAttributes());
    }
}
