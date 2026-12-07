package dev.azoolotl.frieren.client;

import dev.azoolotl.frieren.FrierenMod;
import dev.azoolotl.frieren.entity.FrierenEntity;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;

/** Renders Frieren using Minecraft's native player geometry and skin UV layout. */
public final class FrierenRenderer extends HumanoidMobRenderer<FrierenEntity, AvatarRenderState, PlayerModel> {
    private static final Identifier TEXTURE = FrierenMod.id("textures/entity/frieren.png");

    public FrierenRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel(context.bakeLayer(ModelLayers.PLAYER), false), 0.38F);
        this.addLayer(new ItemInHandLayer<>(this));
    }

    @Override
    public AvatarRenderState createRenderState() {
        return new AvatarRenderState();
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState state) {
        return TEXTURE;
    }
}
