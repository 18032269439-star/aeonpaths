package com.aeonpaths.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/**
 * 初生灵芽：丰饶试炼「守护初生」要护住的小家伙。
 *
 * 一株扎根不动的发光小苗，不是动物——所以不会再出现牛的「生长时间」、
 * 也不会被当成牲口。血量 40 点，和以前那头小牛犊一样耐打；
 * 平时没有目标、不会乱跑，试炼里僵尸照样会冲它来。
 */
public class SproutEntity extends PathfinderMob {
    public SproutEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.ATTACK_DAMAGE, 0.0);
    }

    @Override
    protected void registerGoals() {
        // 无目标：扎根不动，试炼开始时 TrialService 还会再冻住它
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    /** 活气：偶尔飘一点生机粒子，站在那儿也像个活物。 */
    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.isAlive() && this.random.nextInt(45) == 0) {
            ((ServerLevel) this.level()).sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    this.getX(), this.getY() + 0.9, this.getZ(), 1, 0.3, 0.25, 0.3, 0.0);
        }
    }
}
