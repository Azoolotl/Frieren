package dev.azoolotl.frieren.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Server-authoritative first version of Frieren's boss AI.
 * Spell damage, targeting and teleport decisions are performed on the server.
 */
public final class FrierenEntity extends PathfinderMob {
    private static final double TARGET_RANGE = 48.0D;
    private final ServerBossEvent bossBar = new ServerBossEvent(
            net.minecraft.network.chat.Component.literal("Frieren — The Ancient Mage"),
            BossEvent.BossBarColor.PURPLE,
            BossEvent.BossBarOverlay.PROGRESS
    );

    private int spellCooldown = 45;
    private int teleportCooldown = 80;

    public FrierenEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 250;
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 5000.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.34D)
                .add(Attributes.ATTACK_DAMAGE, 22.0D)
                .add(Attributes.FOLLOW_RANGE, TARGET_RANGE)
                .add(Attributes.ARMOR, 16.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 8.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.05D, true));
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 64.0F));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(0, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }

        this.bossBar.setProgress(Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F));
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }

        this.getLookControl().setLookAt(target, 35.0F, 35.0F);
        int phase = this.getPhase();

        if (this.spellCooldown > 0) this.spellCooldown--;
        if (this.teleportCooldown > 0) this.teleportCooldown--;

        if (this.teleportCooldown <= 0 && this.distanceToSqr(target) < 100.0D) {
            this.teleportNearTarget(server, target);
            this.teleportCooldown = phase == 3 ? 42 : 70;
        }

        if (this.spellCooldown <= 0) {
            this.chooseSpell(server, target, phase);
            this.spellCooldown = phase == 3 ? 24 : phase == 2 ? 32 : 45;
        }
    }

    private int getPhase() {
        float healthRatio = this.getHealth() / this.getMaxHealth();
        if (healthRatio <= 0.35F) return 3;
        if (healthRatio <= 0.70F) return 2;
        return 1;
    }

    private void chooseSpell(ServerLevel server, LivingEntity target, int phase) {
        int roll = this.random.nextInt(phase == 1 ? 3 : phase == 2 ? 4 : 5);
        if (roll == 0) {
            this.castZoltraak(server, target, phase);
        } else if (roll == 1 || (phase == 3 && roll == 2)) {
            this.castDestructiveMagic(server, target, phase);
        } else {
            this.castDefensiveMagic(server, phase);
        }
    }

    /** A fast, straight magical beam. The first milestone keeps the beam non-terrain-destructive. */
    private void castZoltraak(ServerLevel server, LivingEntity target, int phase) {
        Vec3 start = this.getEyePosition();
        Vec3 end = target.getEyePosition();
        Vec3 delta = end.subtract(start);
        double distance = delta.length();
        Vec3 direction = delta.normalize();

        for (double step = 0.0D; step < distance; step += 0.55D) {
            Vec3 point = start.add(direction.scale(step));
            server.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 2, 0.025D, 0.025D, 0.025D, 0.0D);
        }

        float damage = phase == 3 ? 42.0F : phase == 2 ? 32.0F : 24.0F;
        target.hurtServer(server, server.damageSources().mobAttack(this), damage);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE, 1.35F, 0.72F);
        server.sendParticles(ParticleTypes.END_ROD, end.x, end.y, end.z, 8, 0.12D, 0.12D, 0.12D, 0.03D);
    }

    /** An area burst around the target; it damages players but does not break blocks. */
    private void castDestructiveMagic(ServerLevel server, LivingEntity target, int phase) {
        double radius = phase == 3 ? 5.5D : 4.0D;
        float damage = phase == 3 ? 36.0F : phase == 2 ? 28.0F : 20.0F;
        AABB area = target.getBoundingBox().inflate(radius);

        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, target.getX(), target.getY() + 0.3D, target.getZ(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.WITCH, target.getX(), target.getY() + 0.5D, target.getZ(), 48, radius * 0.45D, 0.6D, radius * 0.45D, 0.08D);

        List<Player> victims = server.getEntitiesOfClass(Player.class, area,
                player -> player.isAlive() && !player.isCreative() && !player.isSpectator());
        for (Player victim : victims) {
            victim.hurtServer(server, server.damageSources().mobAttack(this), damage);
            double dx = victim.getX() - target.getX();
            double dz = victim.getZ() - target.getZ();
            victim.knockback(1.15D, -dx, -dz);
        }

        server.playSound(null, target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.5F, 0.78F);
    }

    private void castDefensiveMagic(ServerLevel server, int phase) {
        int duration = phase == 3 ? 100 : 75;
        this.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, duration, 1, false, true));
        this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, duration, phase == 3 ? 2 : 1, false, true));
        server.sendParticles(ParticleTypes.ENCHANT, this.getX(), this.getY() + 1.0D, this.getZ(), 42, 0.8D, 1.0D, 0.8D, 0.6D);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE, 1.2F, 0.65F);
    }

    private void teleportNearTarget(ServerLevel server, LivingEntity target) {
        double dx = this.getX() - target.getX();
        double dz = this.getZ() - target.getZ();
        double length = Math.max(0.001D, Math.sqrt(dx * dx + dz * dz));
        double x = target.getX() + (dx / length) * 3.0D;
        double z = target.getZ() + (dz / length) * 3.0D;

        if (this.randomTeleport(x, target.getY(), z, false)) {
            server.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1.0D, this.getZ(), 28, 0.4D, 0.8D, 0.4D, 0.1D);
            server.playSound(null, this.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 0.8F);
        }
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        this.bossBar.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        this.bossBar.removePlayer(player);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public void remove(RemovalReason reason) {
        super.remove(reason);
        this.bossBar.removeAllPlayers();
    }
}
