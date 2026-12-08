package dev.azoolotl.frieren.item;

import dev.azoolotl.frieren.FrierenMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

public final class ModItems {
    private static final ResourceKey<Item> RED_CRESCENT_STAFF_KEY =
            ResourceKey.create(Registries.ITEM, FrierenMod.id("red_crescent_staff"));

    public static final Item RED_CRESCENT_STAFF = Registry.register(
            BuiltInRegistries.ITEM,
            RED_CRESCENT_STAFF_KEY,
            new Item(new Item.Properties().setId(RED_CRESCENT_STAFF_KEY).stacksTo(1))
    );

    private static final ResourceKey<Item> PURPLE_MAGE_STAFF_KEY =
            ResourceKey.create(Registries.ITEM, FrierenMod.id("purple_mage_staff"));

    public static final Item PURPLE_MAGE_STAFF = Registry.register(
            BuiltInRegistries.ITEM,
            PURPLE_MAGE_STAFF_KEY,
            new Item(new Item.Properties().setId(PURPLE_MAGE_STAFF_KEY).stacksTo(1))
    );

    private ModItems() {
    }

    public static void initialize() {
        // Forces registration before entity instances equip the item.
    }
}
