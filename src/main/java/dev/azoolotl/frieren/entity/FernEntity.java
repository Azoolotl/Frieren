package dev.azoolotl.frieren.entity;

import dev.azoolotl.frieren.item.ModItems;
import dev.azoolotl.frieren.sound.ModSounds;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

public final class FernEntity extends PathfinderMob {
    private static final double TARGET_RANGE = 56.0D;
    private final ServerBossEvent bossBar = new ServerBossEvent(
            Component.literal("Fern — The First-Class Mage"),
            BossEvent.BossBarColor.PINK, BossEvent.BossBarOverlay.PROGRESS);

    private boolean companionMode;
    private int spellCooldown = 32;
    private int targetSwapCooldown;
    private int movementCooldown;
    private int jumpCooldown = 40;
    private int manaStepCooldown;
    private int focusTicks;

    public FernEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.xpReward = 150;
        this.setPersistenceRequired();
        this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.PURPLE_MAGE_STAFF));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1800.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.27D)
                .add(Attributes.ATTACK_DAMAGE, 12.0D)
                .add(Attributes.FOLLOW_RANGE, TARGET_RANGE)
                .add(Attributes.ARMOR, 10.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 5.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.55D);
    }

    public void setCompanionMode(boolean value) {
        this.companionMode = value;
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        return super.isAlliedTo(entity) || entity instanceof FrierenEntity;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 56.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(0, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        if (!(this.level() instanceof ServerLevel server)) return;

        this.bossBar.setProgress(Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F));
        if (this.spellCooldown > 0) this.spellCooldown--;
        if (this.targetSwapCooldown > 0) this.targetSwapCooldown--;
        if (this.manaStepCooldown > 0) this.manaStepCooldown--;
        this.selectTarget(server);

        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            if (this.companionMode) {
                FrierenEntity frieren = this.findFrieren(server);
                if (frieren != null && this.distanceToSqr(frieren) > 64.0D) {
                    this.getNavigation().moveTo(frieren, 1.05D);
                } else {
                    this.getNavigation().stop();
                }
            }
            return;
        }

        this.getLookControl().setLookAt(target, 40.0F, 40.0F);
        this.tickMovement(target);
        this.tickJumping(target);
        if (this.spellCooldown <= 0) {
            this.castSpell(server, target);
            this.spellCooldown = this.getPhase() == 3 ? 34 : this.getPhase() == 2 ? 39 : 46;
        }
    }

    private int getPhase() {
        float ratio = this.getHealth() / this.getMaxHealth();
        return ratio <= 0.30F ? 3 : ratio <= 0.65F ? 2 : 1;
    }

    private FernEntity findFrieren(ServerLevel server) {
        return server.getEntitiesOfClass(FrierenEntity.class, this.getBoundingBox().inflate(TARGET_RANGE),
                entity -> entity.isAlive()).stream()
                .min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
    }

    private void selectTarget(ServerLevel server) {
        if (this.companionMode) {
            FrierenEntity frieren = this.findFrieren(server);
            if (frieren == null) {
                this.setTarget(null);
                return;
            }
            LivingEntity shared = frieren.getTarget();
            if (shared instanceof Player player && player.isAlive()
                    && !player.isCreative() && !player.isSpectator()) {
                this.setTarget(player);
            } else if (frieren.getLastHurtByMob() instanceof Player attacker
                    && attacker.isAlive() && !attacker.isCreative() && !attacker.isSpectator()) {
                this.setTarget(attacker);
            } else {
                this.setTarget(null);
            }
            return;
        }

        if (this.targetSwapCooldown > 0 && this.getTarget() != null && this.getTarget().isAlive()) {
            this.focusTicks++;
            return;
        }
        Player current = this.getTarget() instanceof Player player ? player : null;
        Player best = server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(TARGET_RANGE),
                player -> player.isAlive() && !player.isCreative() && !player.isSpectator()).stream()
                .max(Comparator.comparingDouble(player -> {
                    double score = -this.distanceToSqr(player) * 0.055D - player.getHealth() * 0.35D;
                    if (player == current && this.focusTicks > 85) score -= 24.0D;
                    if (player == this.getLastHurtByMob()) score += 16.0D;
                    return score;
                })).orElse(null);
        if (best != null && best != current) {
            this.setTarget(best);
            this.focusTicks = 0;
        } else if (best != null) {
            this.focusTicks++;
        }
        this.targetSwapCooldown = 28;
    }

    private void tickMovement(LivingEntity target) {
        if (this.movementCooldown > 0) {
            this.movementCooldown--;
            return;
        }
        this.movementCooldown = 9;
        double distance = this.distanceToSqr(target);
        if (distance < 49.0D && this.manaStepCooldown <= 0) {
            this.castManaStep(target);
            return;
        }
        if (distance > 22.0D * 22.0D) {
            this.getNavigation().moveTo(target, 1.12D);
            return;
        }
        Vec3 away = this.position().subtract(target.position()).multiply(1.0D, 0.0D, 1.0D);
        if (away.lengthSqr() < 0.001D) away = new Vec3(1.0D, 0.0D, 0.0D);
        away = away.normalize();
        Vec3 side = new Vec3(-away.z, 0.0D, away.x).scale(this.random.nextBoolean() ? 1.0D : -1.0D);
        Vec3 destination = target.position().add(away.scale(10.5D)).add(side.scale(5.0D));
        this.getNavigation().moveTo(destination.x, target.getY(), destination.z, 1.08D);
    }

    private void tickJumping(LivingEntity target) {
        if (this.jumpCooldown > 0) {
            this.jumpCooldown--;
            return;
        }
        if (this.onGround() && this.distanceToSqr(target) > 100.0D && this.random.nextFloat() < 0.5F) {
            this.getJumpControl().jump();
            Vec3 velocity = this.getDeltaMovement();
            this.setDeltaMovement(velocity.x, Math.max(velocity.y, 0.38D), velocity.z);
        }
        this.jumpCooldown = 42 + this.random.nextInt(28);
    }

    private void castSpell(ServerLevel server, LivingEntity target) {
        int phase = this.getPhase();
        int count = phase == 3 ? 6 : phase == 2 ? 5 : 4;
        int spell = this.random.nextInt(count);
        switch (spell) {
            case 0 -> this.castRapidZoltraak(server, target, phase);
            case 1 -> this.castZoltraakRain(server, phase);
            case 2 -> this.castBarrier(server, phase);
            case 3 -> this.castManaStep(target);
            case 4 -> this.castPointBlank(server, target);
            default -> this.castMultiTargetLock(server, phase);
        }
    }

    private void castRapidZoltraak(ServerLevel server, LivingEntity target, int phase) {
        Vec3 start = this.getEyePosition();
        Vec3 end = target.getEyePosition();
        int shots = phase == 3 ? 7 : phase == 2 ? 6 : 4;
        for (int shot = 0; shot < shots; shot++) {
            double offset = (shot - (shots - 1) / 2.0D) * 0.16D;
            Vec3 point = end.add(offset, offset * 0.25D, -offset);
            this.drawShot(server, start, point);
        }
        target.hurtServer(server, server.damageSources().mobAttack(this), phase == 3 ? 32.0F : 25.0F);
        server.sendParticles(ParticleTypes.WITCH, end.x, end.y, end.z,
                22, 0.2D, 0.2D, 0.2D, 0.08D);
        server.playSound(null, this.blockPosition(), ModSounds.FERN_RAPID_ZOLTRAAK,
                SoundSource.HOSTILE, 1.55F, 1.0F);
    }

    private void castZoltraakRain(ServerLevel server, int phase) {
        List<Player> victims = server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(40.0D),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator()).stream()
                .sorted(Comparator.comparingDouble(this::distanceToSqr)).limit(3).toList();
        for (Player player : victims) {
            double x = player.getX() + (this.random.nextDouble() - 0.5D) * 2.0D;
            double z = player.getZ() + (this.random.nextDouble() - 0.5D) * 2.0D;
            server.sendParticles(ParticleTypes.END_ROD, x, player.getY() + 8.0D, z,
                    28, 0.12D, 0.16D, 0.12D, 0.05D);
            server.sendParticles(ParticleTypes.WITCH, x, player.getY() + 0.7D, z,
                    36, 0.32D, 0.35D, 0.32D, 0.09D);
            player.hurtServer(server, server.damageSources().mobAttack(this), phase == 3 ? 23.0F : 18.0F);
        }
        server.playSound(null, this.blockPosition(), ModSounds.FERN_ZOLTRAAK_RAIN,
                SoundSource.HOSTILE, 1.55F, 1.0F);
    }

    private void castBarrier(ServerLevel server, int phase) {
        int duration = phase == 3 ? 100 : 80;
        this.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, duration, 1, false, true));
        this.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, phase == 3 ? 2 : 1, false, true));
        this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, duration, 0, false, true));
        server.sendParticles(ParticleTypes.ENCHANT, this.getX(), this.getY() + 1.0D, this.getZ(),
                58, 0.8D, 1.0D, 0.8D, 0.6D);
        server.playSound(null, this.blockPosition(), ModSounds.FERN_BARRIER,
                SoundSource.HOSTILE, 1.35F, 1.0F);
    }

    private void castManaStep(LivingEntity target) {
        if (this.manaStepCooldown > 0) return;
        Vec3 away = this.position().subtract(target.position()).multiply(1.0D, 0.0D, 1.0D);
        if (away.lengthSqr() < 0.001D) away = new Vec3(1.0D, 0.0D, 0.0D);
        away = away.normalize();
        this.setDeltaMovement(away.x * 1.52D, 0.22D, away.z * 1.52D);
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 0.8D, this.getZ(),
                    32, 0.45D, 0.7D, 0.45D, 0.12D);
            server.playSound(null, this.blockPosition(), ModSounds.FERN_MANA_STEP,
                    SoundSource.HOSTILE, 1.3F, 1.05F);
        }
        this.manaStepCooldown = 90;
    }

    private void castPointBlank(ServerLevel server, LivingEntity target) {
        if (this.distanceToSqr(target) > 81.0D) {
            this.castRapidZoltraak(server, target, this.getPhase());
            return;
        }
        Vec3 direction = target.getEyePosition().subtract(this.getEyePosition()).normalize();
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, target.getX(), target.getY() + 0.5D, target.getZ(),
                1, 0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.WITCH, target.getX(), target.getY() + 0.8D, target.getZ(),
                48, 0.35D, 0.45D, 0.35D, 0.1D);
        target.hurtServer(server, server.damageSources().mobAttack(this), 30.0F);
        target.setDeltaMovement(target.getDeltaMovement().add(direction.scale(1.55D)).add(0.0D, 0.35D, 0.0D));
        server.playSound(null, target.blockPosition(), ModSounds.FERN_POINT_BLANK,
                SoundSource.HOSTILE, 1.7F, 0.95F);
    }

    private void castMultiTargetLock(ServerLevel server, int phase) {
        List<Player> victims = server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(44.0D),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator()).stream()
                .sorted(Comparator.comparingDouble(this::distanceToSqr)).limit(5).toList();
        for (Player player : victims) {
            Vec3 start = this.getEyePosition();
            Vec3 end = player.getEyePosition();
            this.drawShot(server, start, end);
            server.sendParticles(ParticleTypes.ENCHANT, end.x, end.y, end.z, 12,
                    0.15D, 0.15D, 0.15D, 0.1D);
            player.hurtServer(server, server.damageSources().mobAttack(this), phase == 3 ? 20.0F : 16.0F);
        }
        server.playSound(null, this.blockPosition(), ModSounds.FERN_TARGET_LOCK,
                SoundSource.HOSTILE, 1.55F, 1.0F);
    }

    private void drawShot(ServerLevel server, Vec3 start, Vec3 end) {
        Vec3 delta = end.subtract(start);
        double distance = delta.length();
        if (distance < 0.001D) return;
        Vec3 direction = delta.normalize();
        for (double step = 0.0D; step < distance; step += 0.34D) {
            Vec3 point = start.add(direction.scale(step));
            server.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z,
                    2, 0.035D, 0.035D, 0.035D, 0.01D);
            server.sendParticles(ParticleTypes.WITCH, point.x, point.y, point.z,
                    1, 0.02D, 0.02D, 0.02D, 0.01D);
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
