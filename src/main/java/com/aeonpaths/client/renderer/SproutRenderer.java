package com.aeonpaths.client.renderer;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.client.model.SproutModel;
import com.aeonpaths.entity.SproutEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** 初生灵芽渲染器：本体贴图＋一层发光层（只有金色花苞部分发光，夜里也看得见）。 */
public class SproutRenderer extends MobRenderer<SproutEntity, SproutModel> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "textures/entity/sprout.png");
    private static final ResourceLocation GLOW_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "textures/entity/sprout_glow.png");

    public SproutRenderer(EntityRendererProvider.Context context) {
        super(context, new SproutModel(context.bakeLayer(SproutModel.LAYER)), 0.4f);
        this.addLayer(new GlowLayer(this));
    }

    @Override
    public ResourceLocation getTextureLocation(SproutEntity entity) {
        return TEXTURE;
    }

    /** 发光层：用发光贴图（除花苞外全透明）按全亮度再描一遍模型——蜘蛛眼同款做法。 */
    private static final class GlowLayer extends RenderLayer<SproutEntity, SproutModel> {
        GlowLayer(SproutRenderer parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                           SproutEntity entity, float limbSwing, float limbSwingAmount,
                           float partialTicks, float ageInTicks, float netHeadYaw, float headPitch) {
            VertexConsumer consumer = buffer.getBuffer(RenderType.eyes(GLOW_TEXTURE));
            this.getParentModel().renderToBuffer(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
        }
    }
}
