package com.minerbot;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;

public class MinerMod implements ModInitializer {
    public static final String MODID = "minerbot";
    public static EntityType<MinerEntity> MINER;

    @Override
    public void onInitialize() {
        MINER = Registry.register(BuiltInRegistries.ENTITY_TYPE, new ResourceLocation(MODID, "miner_bot"),
                FabricEntityTypeBuilder.<MinerEntity>create(MobCategory.MISC, MinerEntity::new)
                        .dimensions(EntityDimensions.fixed(0.6F, 1.8F))
                        .fireImmune()
                        .trackRangeBlocks(80)
                        .trackedUpdateRate(1)
                        .build());
        FabricDefaultAttributeRegistry.register(MINER, Mob.createMobAttributes());
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> MinerCommand.register(dispatcher));
    }
}
