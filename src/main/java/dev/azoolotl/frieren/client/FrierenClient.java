package dev.azoolotl.frieren.client;

import dev.azoolotl.frieren.entity.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.renderer.entity.EntityRenderers;

public final class FrierenClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRenderers.register(ModEntities.FRIEREN, FrierenRenderer::new);
        EntityRenderers.register(ModEntities.FERN, FernRenderer::new);
    }
}
