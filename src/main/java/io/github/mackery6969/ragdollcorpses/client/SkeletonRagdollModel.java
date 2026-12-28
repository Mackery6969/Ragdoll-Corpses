package io.github.mackery6969.ragdollcorpses.client;

import dev.leo.sableplayerragdoll.entity.RagdollDollEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;

/**
 * A vanilla skeleton in the shape of a player model. Sable Ragdolls draws armor, held items and
 * accessories around a {@link PlayerModel}, so all of that keeps working on the bones.
 */
public final class SkeletonRagdollModel {
    public static final PlayerSkin SKIN = new PlayerSkin(
            ResourceLocation.withDefaultNamespace("textures/entity/skeleton/skeleton.png"),
            null, null, null, PlayerSkin.Model.WIDE, true);

    private SkeletonRagdollModel() {
    }

    public static PlayerModel<RagdollDollEntity> create() {
        MeshDefinition mesh = PlayerModel.createMesh(CubeDeformation.NONE, false);
        PartDefinition root = mesh.getRoot();
        limb(root, "right_arm", 40, false, -2.0F, PartPose.offset(-5.0F, 2.0F, 0.0F));
        limb(root, "left_arm", 40, true, -2.0F, PartPose.offset(5.0F, 2.0F, 0.0F));
        limb(root, "right_leg", 0, false, 0.0F, PartPose.offset(-1.9F, 12.0F, 0.0F));
        limb(root, "left_leg", 0, true, 0.0F, PartPose.offset(1.9F, 12.0F, 0.0F));
        // Parts of a player skin that a skeleton texture doesn't have.
        for (String part : new String[]{"ear", "cloak", "jacket", "left_sleeve", "right_sleeve", "left_pants", "right_pants"}) {
            root.addOrReplaceChild(part, CubeListBuilder.create(), PartPose.ZERO);
        }
        return new PlayerModel<>(LayerDefinition.create(mesh, 64, 32).bakeRoot(), false);
    }

    private static void limb(PartDefinition root, String name, int textureX, boolean mirror, float top, PartPose pose) {
        root.addOrReplaceChild(name,
                CubeListBuilder.create().texOffs(textureX, 16).mirror(mirror).addBox(-1.0F, top, -1.0F, 2.0F, 12.0F, 2.0F), pose);
    }
}
