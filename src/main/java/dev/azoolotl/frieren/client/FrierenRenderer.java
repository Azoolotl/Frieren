package dev.azoolotl.frieren.client;

import dev.azoolotl.frieren.FrierenMod;
import dev.azoolotl.frieren.entity.FrierenEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

/**
 * Uses a non-avatar render state so the dispatcher does not route Frieren
 * through the default player renderer and replace her texture with Steve's.
 */
public final class FrierenRenderer extends HumanoidMobRenderer<
        FrierenEntity, HumanoidRenderState, HumanoidModel<HumanoidRenderState>> {
    private static final Identifier TEXTURE = FrierenMod.id("textures/entity/frieren.png");

    public FrierenRenderer(EntityRendererProvider.Context context) {
        super(context, createSlimModel(context), 0.38F);
        this.addLayer(new ItemInHandLayer<>(this));
    }

    private static HumanoidModel<HumanoidRenderState> createSlimModel(EntityRendererProvider.Context context) {
        HumanoidModel<HumanoidRenderState> model =
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM));
        return model;
    }

    @Override
    public HumanoidRenderState createRenderState() {
        return new HumanoidRenderState();
    }

    @Override
    public Identifier getTextureLocation(HumanoidRenderState state) {
        return TEXTURE;
    }
}
