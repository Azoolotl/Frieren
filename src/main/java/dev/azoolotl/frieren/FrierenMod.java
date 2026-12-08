package dev.azoolotl.frieren;

import dev.azoolotl.frieren.command.FrierenCommands;
import dev.azoolotl.frieren.entity.ModEntities;
import dev.azoolotl.frieren.item.ModItems;
import dev.azoolotl.frieren.sound.ModSounds;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class FrierenMod implements ModInitializer {
    public static final String MOD_ID = "frieren";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        ModItems.initialize();
        ModSounds.initialize();
        ModEntities.initialize();
        FrierenCommands.register();
        LOGGER.info("Frieren — The Ancient Mage has awakened.");
    }
}
