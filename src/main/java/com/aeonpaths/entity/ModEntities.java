package com.aeonpaths.entity;

import com.aeonpaths.AeonPaths;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 本 mod 自带的实体类型：目前只有试炼用的初生灵芽。 */
public final class ModEntities {
    private ModEntities() {
    }

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, AeonPaths.MODID);

    /** 初生灵芽：扎根的发光小苗，自然界不生成，只由丰饶试炼刷出来。 */
    public static final DeferredHolder<EntityType<?>, EntityType<SproutEntity>> SPROUT =
            ENTITIES.register("sprout", () -> EntityType.Builder.of(SproutEntity::new, MobCategory.MISC)
                    .sized(0.7F, 1.3F)
                    .clientTrackingRange(10)
                    .build("sprout"));

    public static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
        modBus.addListener(ModEntities::registerAttributes);
    }

    private static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(SPROUT.get(), SproutEntity.createAttributes().build());
    }
}
