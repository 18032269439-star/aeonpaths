package com.aeonpaths.client.model;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.entity.SproutEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * 初生灵芽模型：土丘基座＋嫩茎＋两片叶子＋金色花苞（带发光尖）。
 * 动画只有轻摆：整株从基座缓缓摇、叶子小幅扇动、花苞带一点滞后跟摆，看起来是活的。
 * UV 布局与贴图绘制脚本一一对应（64×64）：土丘 (0,0)、茎 (0,12)、左叶 (12,12)、
 * 右叶 (12,20)、花苞 (0,28)、苞尖 (24,28)。
 */
public class SproutModel extends EntityModel<SproutEntity> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(
            ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "sprout"), "main");

    private final ModelPart root;
    private final ModelPart plant;
    private final ModelPart leafL;
    private final ModelPart leafR;
    private final ModelPart budGroup;

    public SproutModel(ModelPart root) {
        super();
        this.root = root;
        this.plant = root.getChild("plant");
        this.leafL = this.plant.getChild("leaf_l");
        this.leafR = this.plant.getChild("leaf_r");
        this.budGroup = this.plant.getChild("bud_group");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition plant = root.addOrReplaceChild("plant", CubeListBuilder.create(),
                PartPose.offset(0.0f, 24.0f, 0.0f));
        plant.addOrReplaceChild("mound", CubeListBuilder.create().texOffs(0, 0)
                .addBox(-4.0f, -2.0f, -4.0f, 8, 2, 8), PartPose.ZERO);
        plant.addOrReplaceChild("stem", CubeListBuilder.create().texOffs(0, 12)
                .addBox(-1.0f, -11.0f, -1.0f, 2, 9, 2), PartPose.ZERO);
        plant.addOrReplaceChild("leaf_l", CubeListBuilder.create().texOffs(12, 12)
                .addBox(-7.0f, -0.5f, -2.0f, 7, 1, 4),
                PartPose.offsetAndRotation(-1.0f, -8.0f, 0.0f, 0.0f, 0.0f, -0.45f));
        plant.addOrReplaceChild("leaf_r", CubeListBuilder.create().texOffs(12, 20)
                .addBox(0.0f, -0.5f, -2.0f, 7, 1, 4),
                PartPose.offsetAndRotation(1.0f, -9.0f, 0.0f, 0.0f, 0.0f, 0.45f));
        PartDefinition budGroup = plant.addOrReplaceChild("bud_group", CubeListBuilder.create(),
                PartPose.offset(0.0f, -11.0f, 0.0f));
        budGroup.addOrReplaceChild("bud", CubeListBuilder.create().texOffs(0, 28)
                .addBox(-2.5f, -6.0f, -2.5f, 5, 6, 5), PartPose.ZERO);
        budGroup.addOrReplaceChild("bud_tip", CubeListBuilder.create().texOffs(24, 28)
                .addBox(-1.5f, -7.5f, -1.5f, 3, 3, 3), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void renderToBuffer(com.mojang.blaze3d.vertex.PoseStack poseStack,
                               com.mojang.blaze3d.vertex.VertexConsumer consumer,
                               int packedLight, int packedOverlay, int color) {
        this.root.render(poseStack, consumer, packedLight, packedOverlay, color);
    }

    @Override
    public void setupAnim(SproutEntity entity, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float netHeadYaw, float headPitch) {
        this.plant.zRot = Mth.sin(ageInTicks * 0.06f) * 0.05f;
        this.plant.xRot = Mth.cos(ageInTicks * 0.045f) * 0.03f;
        this.leafL.zRot = -0.45f + Mth.sin(ageInTicks * 0.09f) * 0.06f;
        this.leafR.zRot = 0.45f + Mth.cos(ageInTicks * 0.09f) * 0.06f;
        this.budGroup.zRot = Mth.sin(ageInTicks * 0.06f - 0.5f) * 0.07f;
    }
}
