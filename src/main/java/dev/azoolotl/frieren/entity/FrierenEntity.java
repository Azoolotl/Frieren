package dev.azoolotl.frieren.entity;

import dev.azoolotl.frieren.item.ModItems;
import dev.azoolotl.frieren.sound.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.animal.golem.IronGolem;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative boss AI. All damage, spell selection and teleportation
 * happen on the logical server so multiplayer clients cannot duplicate attacks.
 */
public final class FrierenEntity extends PathfinderMob {
    private static final double TARGET_RANGE = 48.0D;

    private final ServerBossEvent bossBar = new ServerBossEvent(
            net.minecraft.network.chat.Component.literal("Frieren — The Ancient Mage"),
            BossEvent.BossBarColor.PURPLE,
            BossEvent.BossBarOverlay.PROGRESS
    );

    private int spellCooldown = 35;
    private int flightCooldown = 300;
    private int flightTicks = 0;
    private boolean diving = false;
    private int diveTicks = 0;
    private int blackHoleCooldown = 0;
    private int golemCooldown = 0;
    private int arcaneGolemTicks = 0;
    private int golemLightningCooldown = 0;
    private int targetSwitchCooldown = 0;
    private int movementDecisionCooldown = 0;
    private int jumpCooldown = 35;
    private int targetFocusTicks = 0;
    private int lastDamageTimestamp = 0;
    private double diveTargetX;
    private double diveTargetZ;
    private final Map<UUID, Double> threatScores = new HashMap<>();
    private IronGolem arcaneGolem;

    public FrierenEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 250;
        this.setPersistenceRequired();
        this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.RED_CRESCENT_STAFF));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 5000.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.20D)
                .add(Attributes.ATTACK_DAMAGE, 22.0D)
                .add(Attributes.FOLLOW_RANGE, TARGET_RANGE)
                .add(Attributes.ARMOR, 16.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 8.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void registerGoals() {
        // Frieren is designed as a ranged mage: she watches, casts and repositions
        // instead of blindly charging into melee range.
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 64.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(0, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }

        this.bossBar.setProgress(Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F));
        this.updateThreatFromDamage();
        this.updateStrategicTarget(server);

        LivingEntity target = this.getTarget();
        if (this.spellCooldown > 0) this.spellCooldown--;
        if (this.flightCooldown > 0) this.flightCooldown--;
        if (this.blackHoleCooldown > 0) this.blackHoleCooldown--;
        if (this.golemCooldown > 0) this.golemCooldown--;

        this.tickArcaneGolem(server);
        if (target == null || !target.isAlive()) {
            this.getNavigation().stop();
            return;
        }

        this.getLookControl().setLookAt(target, 35.0F, 35.0F);
        int phase = this.getPhase();
        this.tickStrategicMovement(server, target);
        this.tickJumping(target);
        this.tickFlight(server, target);
        if (this.spellCooldown <= 0 && this.flightTicks == 0 && !this.diving) {
            this.chooseSpell(server, target, phase);
            this.spellCooldown = phase == 3 ? 42 : phase == 2 ? 48 : 55;
        }
    }

    /** Tracks the players who are actively putting pressure on Frieren. */
    private void updateThreatFromDamage() {
        int timestamp = this.getLastHurtByMobTimestamp();
        if (timestamp != this.lastDamageTimestamp) {
            this.lastDamageTimestamp = timestamp;
            LivingEntity attacker = this.getLastHurtByMob();
            if (attacker instanceof Player player && player.isAlive()) {
                this.threatScores.merge(player.getUUID(), 28.0D, Double::sum);
            }
        }

        this.threatScores.replaceAll((uuid, score) -> score * 0.997D);
        this.threatScores.entrySet().removeIf(entry -> entry.getValue() < 0.35D);
    }

    /** Re-evaluates nearby opponents rather than focusing one player forever. */
    private void updateStrategicTarget(ServerLevel server) {
        if (this.targetSwitchCooldown > 0) {
            this.targetSwitchCooldown--;
            if (this.getTarget() != null && this.getTarget().isAlive()) this.targetFocusTicks++;
            return;
        }

        Player current = this.getTarget() instanceof Player player ? player : null;
        Player best = server.getEntitiesOfClass(Player.class,
                        this.getBoundingBox().inflate(TARGET_RANGE),
                        player -> player.isAlive() && !player.isCreative() && !player.isSpectator())
                .stream()
                .max(Comparator.comparingDouble(player -> {
                    double threat = this.threatScores.getOrDefault(player.getUUID(), 0.0D);
                    double score = threat * 5.0D
                            - this.distanceToSqr(player) * 0.05D
                            - player.getHealth() * 0.7D;
                    if (player == current && this.targetFocusTicks > 70) score -= 42.0D;
                    return score;
                }))
                .orElse(null);

        if (best != null && best != current) {
            this.setTarget(best);
            this.targetFocusTicks = 0;
        } else if (best != null) {
            this.targetFocusTicks++;
        }
        this.targetSwitchCooldown = 35;
    }

    /** Retreat from nearby attackers; otherwise circle at a useful mage distance. */
    private void tickStrategicMovement(ServerLevel server, LivingEntity target) {
        if (this.arcaneGolem != null && this.getVehicle() == this.arcaneGolem) return;
        if (this.flightTicks > 0 || this.diving) return;
        if (this.movementDecisionCooldown > 0) {
            this.movementDecisionCooldown--;
            return;
        }
        this.movementDecisionCooldown = 10;

        Player closest = server.getEntitiesOfClass(Player.class,
                        this.getBoundingBox().inflate(10.0D),
                        player -> player.isAlive() && !player.isCreative() && !player.isSpectator())
                .stream()
                .min(Comparator.comparingDouble(player -> this.distanceToSqr(player)))
                .orElse(null);

        if (closest != null && this.distanceToSqr(closest) < 64.0D) {
            Vec3 away = this.position().subtract(closest.position());
            away = new Vec3(away.x, 0.0D, away.z);
            if (away.lengthSqr() < 0.001D) {
                double angle = this.random.nextDouble() * Math.PI * 2.0D;
                away = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
            }
            Vec3 destination = this.position().add(away.normalize().scale(14.0D));
            this.getNavigation().moveTo(destination.x, this.getY(), destination.z, 1.15D);
            return;
        }

        double distanceSquared = this.distanceToSqr(target);
        if (distanceSquared > 22.0D * 22.0D) {
            this.getNavigation().moveTo(target, 1.0D);
            return;
        }

        Vec3 away = this.position().subtract(target.position());
        away = new Vec3(away.x, 0.0D, away.z);
        if (away.lengthSqr() < 0.001D) away = new Vec3(1.0D, 0.0D, 0.0D);
        away = away.normalize();
        Vec3 tangent = new Vec3(-away.z, 0.0D, away.x)
                .scale(this.random.nextBoolean() ? 1.0D : -1.0D);
        Vec3 direction = tangent.add(away.scale(0.35D)).normalize();
        double orbitRadius = distanceSquared < 100.0D ? 14.0D : 9.0D;
        Vec3 destination = target.position().add(direction.scale(orbitRadius));
        this.getNavigation().moveTo(destination.x, target.getY(), destination.z, 0.95D);
    }

    /** Short, irregular hops while repositioning keep her mobile without bunny-hopping. */
    private void tickJumping(LivingEntity target) {
        if (this.jumpCooldown > 0) {
            this.jumpCooldown--;
            return;
        }
        if (this.onGround() && !this.isInWater()
                && this.distanceToSqr(target) > 9.0D && this.random.nextFloat() < 0.45F) {
            this.getJumpControl().jump();
            Vec3 velocity = this.getDeltaMovement();
            this.setDeltaMovement(velocity.x, Math.max(velocity.y, 0.42D), velocity.z);
        }
        this.jumpCooldown = 38 + this.random.nextInt(30);
    }

    private int getPhase() {
        float healthRatio = this.getHealth() / this.getMaxHealth();
        if (healthRatio <= 0.35F) return 3;
        if (healthRatio <= 0.70F) return 2;
        return 1;
    }

    private void chooseSpell(ServerLevel server, LivingEntity target, int phase) {
        if (phase == 3 && this.blackHoleCooldown <= 0 && this.random.nextInt(3) == 0) {
            this.castBlackHole(server, target);
            this.blackHoleCooldown = 260;
            return;
        }
        int spellCount = phase == 3 ? 12 : phase == 2 ? 11 : 9;
        int roll = this.random.nextInt(spellCount);

        switch (roll) {
            case 0 -> this.castZoltraak(server, target, phase);
            case 1 -> this.castDestructiveMagic(server, target, phase);
            case 2 -> this.castDefensiveMagic(server, phase);
            case 3 -> this.castBindingMagic(server, target, phase);
            case 4 -> this.castZoltraakBarrage(server, target, phase);
            case 5 -> {
                if (this.golemCooldown <= 0) this.castArcaneGolem(server, target);
                else this.castDestructiveMagic(server, target, phase);
            }
            case 6 -> this.castVollzanbel(server, target, phase);
            case 7 -> this.castJudradjim(server, phase);
            case 8 -> this.castJilwer(server);
            case 9 -> this.castMeteorRain(server, phase);
            case 10 -> this.castGravityMagic(server, target, phase);
            default -> this.castAncientMagic(server, target, phase);
        }
    }

    /** Wide Zoltraak beam that drills through blocks and pierces every living target in its path. */
    private void castZoltraak(ServerLevel server, LivingEntity target, int phase) {
        Vec3 start = this.getEyePosition();
        Vec3 direction = target.getEyePosition().subtract(start);
        if (direction.lengthSqr() < 0.001D) return;
        direction = direction.normalize();

        double range = Math.max(22.0D, Math.min(48.0D, this.distanceTo(target) + 14.0D));
        float damage = phase == 3 ? 34.0F : phase == 2 ? 29.0F : 24.0F;
        Set<UUID> hitEntities = new HashSet<>();
        BlockPos lastBlock = null;

        for (double step = 0.0D; step <= range; step += 0.28D) {
            Vec3 point = start.add(direction.scale(step));
            BlockPos blockPos = BlockPos.containing(point);
            if (!blockPos.equals(lastBlock)) {
                lastBlock = blockPos;
                var state = server.getBlockState(blockPos);
                if (!state.isAir() && server.getBlockEntity(blockPos) == null
                        && state.getDestroySpeed(server, blockPos) >= 0.0F) {
                    server.destroyBlock(blockPos, true, this);
                }
            }

            server.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z,
                    3, 0.13D, 0.13D, 0.13D, 0.01D);
            server.sendParticles(ParticleTypes.WITCH, point.x, point.y, point.z,
                    1, 0.09D, 0.09D, 0.09D, 0.015D);

            AABB hitBox = AABB.ofSize(point, 1.15D, 1.15D, 1.15D);
            for (LivingEntity victim : server.getEntitiesOfClass(LivingEntity.class, hitBox,
                    entity -> entity != this && entity != this.arcaneGolem && !(entity instanceof FernEntity)
                            && entity.isAlive() && !entity.isAlliedTo(this))) {
                if (!hitEntities.add(victim.getUUID())) continue;
                victim.hurtServer(server, server.damageSources().mobAttack(this), damage);
                victim.setDeltaMovement(victim.getDeltaMovement()
                        .add(direction.scale(1.25D)).add(0.0D, 0.16D, 0.0D));
            }
        }

        server.playSound(null, this.blockPosition(), ModSounds.ZOLTRAAK,
                SoundSource.HOSTILE, 1.8F, 1.0F);
    }

    /** Three closely spaced beams; visual lanes converge on the target. */
    private void castZoltraakBarrage(ServerLevel server, LivingEntity target, int phase) {
        Vec3 start = this.getEyePosition();
        Vec3 targetPoint = target.getEyePosition();
        Vec3 horizontal = new Vec3(targetPoint.x - start.x, 0.0D, targetPoint.z - start.z).normalize();
        Vec3 perpendicular = new Vec3(-horizontal.z, 0.0D, horizontal.x);

        for (int lane = -1; lane <= 1; lane++) {
            Vec3 end = targetPoint.add(perpendicular.scale(lane * 0.85D));
            this.drawBeam(server, start, end, lane * 0.08D);
        }

        float damage = phase == 3 ? 38.0F : 27.0F;
        target.hurtServer(server, server.damageSources().mobAttack(this), damage);
        server.sendParticles(ParticleTypes.WITCH, target.getX(), target.getY() + 1.0D,
                target.getZ(), 28, 0.35D, 0.45D, 0.35D, 0.08D);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.6F, 0.95F);
    }

    private void drawBeam(ServerLevel server, Vec3 start, Vec3 end, double spread) {
        Vec3 delta = end.subtract(start);
        double distance = delta.length();
        if (distance < 0.001D) {
            return;
        }

        Vec3 direction = delta.normalize();
        for (double step = 0.0D; step < distance; step += 0.42D) {
            Vec3 point = start.add(direction.scale(step));
            server.sendParticles(ParticleTypes.END_ROD,
                    point.x + spread, point.y, point.z - spread,
                    2, 0.025D, 0.025D, 0.025D, 0.0D);
        }
    }

    /** Explosive magic centered on the target. It does not modify terrain. */
    private void castDestructiveMagic(ServerLevel server, LivingEntity target, int phase) {
        double radius = phase == 3 ? 7.0D : phase == 2 ? 5.0D : 4.0D;
        float damage = phase == 3 ? 44.0F : phase == 2 ? 30.0F : 21.0F;
        this.drawMagicCircle(server, target.position(), radius, 48);

        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                target.getX(), target.getY() + 0.3D, target.getZ(),
                1, 0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.WITCH,
                target.getX(), target.getY() + 0.5D, target.getZ(),
                72, radius * 0.45D, 0.7D, radius * 0.45D, 0.10D);

        List<Player> victims = server.getEntitiesOfClass(Player.class,
                target.getBoundingBox().inflate(radius),
                player -> player.isAlive() && !player.isCreative() && !player.isSpectator());

        for (Player victim : victims) {
            victim.hurtServer(server, server.damageSources().mobAttack(this), damage);
            double dx = victim.getX() - target.getX();
            double dz = victim.getZ() - target.getZ();
            victim.knockback(1.35D, -dx, -dz);
        }

        server.playSound(null, target.blockPosition(), ModSounds.MAGIC_HIT_2,
                SoundSource.HOSTILE, 1.55F, 1.0F);
    }

    /** A binding spell that briefly slows and weakens nearby players. */
    private void castBindingMagic(ServerLevel server, LivingEntity target, int phase) {
        double radius = phase == 3 ? 8.0D : 6.0D;
        this.drawMagicCircle(server, target.position(), radius, 56);
        server.sendParticles(ParticleTypes.ENCHANT,
                target.getX(), target.getY() + 1.0D, target.getZ(),
                64, radius * 0.45D, 0.8D, radius * 0.45D, 0.35D);

        List<Player> victims = server.getEntitiesOfClass(Player.class,
                target.getBoundingBox().inflate(radius),
                player -> player.isAlive() && !player.isCreative() && !player.isSpectator());

        for (Player victim : victims) {
            victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 70, 1, false, true));
            victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 70, 0, false, true));
            victim.hurtServer(server, server.damageSources().mobAttack(this),
                    phase == 3 ? 16.0F : 10.0F);
        }

        server.playSound(null, target.blockPosition(), ModSounds.MAGIC_HIT_1,
                SoundSource.HOSTILE, 1.25F, 1.0F);
    }

    /** A stronger barrier that lets Frieren recover during longer fights. */
    private void castDefensiveMagic(ServerLevel server, int phase) {
        int duration = phase == 3 ? 110 : phase == 2 ? 90 : 70;
        this.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, duration,
                phase == 3 ? 2 : 1, false, true));
        this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, duration,
                phase == 3 ? 2 : 1, false, true));
        this.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration,
                phase == 3 ? 3 : 1, false, true));

        server.sendParticles(ParticleTypes.ENCHANT,
                this.getX(), this.getY() + 1.0D, this.getZ(),
                58, 1.0D, 1.1D, 1.0D, 0.75D);
        server.sendParticles(ParticleTypes.END_ROD,
                this.getX(), this.getY() + 1.0D, this.getZ(),
                24, 0.55D, 0.8D, 0.55D, 0.05D);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.25F, 0.65F);
    }

    /**
     * Phase III ultimate: Frieren releases a wide mana shockwave.
     * The attack is deliberately destructive to players, not to placed blocks.
     */
    private void castUnsealedMana(ServerLevel server, LivingEntity target) {
        Vec3 center = target.position();
        for (int ring = 1; ring <= 4; ring++) {
            this.drawMagicCircle(server, center, ring * 2.1D, 64);
        }

        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                center.x, center.y + 0.5D, center.z,
                2, 0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.WITCH,
                center.x, center.y + 1.0D, center.z,
                140, 4.4D, 1.0D, 4.4D, 0.14D);
        server.sendParticles(ParticleTypes.END_ROD,
                this.getX(), this.getY() + 1.0D, this.getZ(),
                90, 1.5D, 1.6D, 1.5D, 0.12D);

        List<Player> victims = server.getEntitiesOfClass(Player.class,
                new AABB(center.x - 9.0D, center.y - 5.0D, center.z - 9.0D,
                        center.x + 9.0D, center.y + 5.0D, center.z + 9.0D),
                player -> player.isAlive() && !player.isCreative() && !player.isSpectator());

        for (Player victim : victims) {
            victim.hurtServer(server, server.damageSources().mobAttack(this), 52.0F);
            victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1, false, true));
            double dx = victim.getX() - center.x;
            double dz = victim.getZ() - center.z;
            victim.knockback(2.0D, -dx, -dz);
        }

        server.playSound(null, target.blockPosition(), ModSounds.MAGIC_HIT_3,
                SoundSource.HOSTILE, 2.0F, 1.0F);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.8F, 0.45F);
    }


    /** Vollzanbel: a wide magical fire blast that punishes clustered opponents. */
    private void castVollzanbel(ServerLevel server, LivingEntity target, int phase) {
        Vec3 center = target.position();
        double radius = phase == 3 ? 9.0D : 7.0D;
        this.drawMagicCircle(server, center, radius, 64);
        server.sendParticles(ParticleTypes.FLAME, center.x, center.y + 0.4D, center.z,
                150, radius * 0.48D, 0.8D, radius * 0.48D, 0.12D);
        server.sendParticles(ParticleTypes.LAVA, center.x, center.y + 0.3D, center.z,
                24, radius * 0.28D, 0.4D, radius * 0.28D, 0.02D);
        for (Player player : server.getEntitiesOfClass(Player.class, target.getBoundingBox().inflate(radius),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator())) {
            player.hurtServer(server, server.damageSources().mobAttack(this),
                    phase == 3 ? 34.0F : phase == 2 ? 29.0F : 24.0F);
            player.setRemainingFireTicks(100);
            Vec3 push = player.position().subtract(center).multiply(1.0D, 0.0D, 1.0D);
            if (push.lengthSqr() > 0.001D) {
                player.setDeltaMovement(player.getDeltaMovement().add(push.normalize().scale(0.42D)));
            }
        }
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y + 0.2D, center.z,
                1, 0.0D, 0.0D, 0.0D, 0.0D);
        server.playSound(null, target.blockPosition(), ModSounds.VOLLZANBEL, SoundSource.HOSTILE, 1.8F, 1.0F);
    }

    /** Judradjim: several precise bolts split across nearby combatants. */
    private void castJudradjim(ServerLevel server, int phase) {
        List<Player> victims = server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(40.0D),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator()).stream()
                .sorted(Comparator.comparingDouble(this::distanceToSqr)).limit(5).toList();
        if (victims.isEmpty()) return;
        for (Player victim : victims) {
            Vec3 start = this.getEyePosition();
            Vec3 end = victim.getEyePosition();
            this.drawBeam(server, start, end, 0.0D);
            server.sendParticles(ParticleTypes.WITCH, end.x, end.y, end.z,
                    18, 0.18D, 0.18D, 0.18D, 0.08D);
            victim.hurtServer(server, server.damageSources().mobAttack(this),
                    phase == 3 ? 22.0F : phase == 2 ? 19.0F : 16.0F);
            victim.setDeltaMovement(victim.getDeltaMovement().add(end.subtract(start).normalize().scale(0.28D)));
        }
        server.playSound(null, this.blockPosition(), ModSounds.JUDRADJIM, SoundSource.HOSTILE, 1.65F, 1.0F);
    }

    /** Jilwer: a quick evasive burst away from the nearest nearby player. */
    private void castJilwer(ServerLevel server) {
        Player closest = server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(14.0D),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator()).stream()
                .min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
        if (closest == null) return;
        Vec3 away = this.position().subtract(closest.position()).multiply(1.0D, 0.0D, 1.0D);
        if (away.lengthSqr() < 0.001D) away = new Vec3(1.0D, 0.0D, 0.0D);
        away = away.normalize();
        this.setDeltaMovement(away.x * 1.35D, 0.26D, away.z * 1.35D);
        server.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 0.9D, this.getZ(),
                42, 0.55D, 0.8D, 0.55D, 0.18D);
        server.playSound(null, this.blockPosition(), ModSounds.JILWER, SoundSource.HOSTILE, 1.4F, 1.0F);
    }

    /** Meteor Rain: impacts are distributed around several combatants. */
    private void castMeteorRain(ServerLevel server, int phase) {
        List<Player> victims = server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(42.0D),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator()).stream()
                .sorted(Comparator.comparingDouble(this::distanceToSqr)).limit(4).toList();
        for (Player player : victims) {
            double x = player.getX() + (this.random.nextDouble() - 0.5D) * 3.5D;
            double z = player.getZ() + (this.random.nextDouble() - 0.5D) * 3.5D;
            server.sendParticles(ParticleTypes.FLAME, x, player.getY() + 9.0D, z,
                    24, 0.3D, 0.2D, 0.3D, 0.08D);
            server.sendParticles(ParticleTypes.FLAME, x, player.getY() + 0.5D, z,
                    45, 0.65D, 0.35D, 0.65D, 0.12D);
            server.sendParticles(ParticleTypes.EXPLOSION, x, player.getY() + 0.3D, z,
                    2, 0.25D, 0.15D, 0.25D, 0.0D);
            if (player.distanceToSqr(x, player.getY(), z) <= 2.8D * 2.8D) {
                player.hurtServer(server, server.damageSources().mobAttack(this),
                        phase == 3 ? 27.0F : 22.0F);
                player.knockback(0.9D, x - player.getX(), z - player.getZ());
            }
        }
        server.playSound(null, this.blockPosition(), ModSounds.METEOR_RAIN, SoundSource.HOSTILE, 1.9F, 1.0F);
    }

    /** Gravity Magic: sustained pull and mild slow; it is not an instant-kill effect. */
    private void castGravityMagic(ServerLevel server, LivingEntity target, int phase) {
        Vec3 center = target.position().add(0.0D, 0.9D, 0.0D);
        double radius = phase == 3 ? 13.0D : 10.0D;
        this.drawMagicCircle(server, center, radius, 72);
        server.sendParticles(ParticleTypes.PORTAL, center.x, center.y, center.z,
                150, 1.1D, 1.3D, 1.1D, 0.22D);
        for (Player player : server.getEntitiesOfClass(Player.class,
                new AABB(center.x - radius, center.y - 7.0D, center.z - radius,
                        center.x + radius, center.y + 7.0D, center.z + radius),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator())) {
            Vec3 pull = center.subtract(player.position()).normalize().scale(0.32D);
            player.setDeltaMovement(player.getDeltaMovement().add(pull));
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 0, false, true));
            player.hurtServer(server, server.damageSources().mobAttack(this), 12.0F);
        }
        server.playSound(null, target.blockPosition(), ModSounds.GRAVITY_MAGIC, SoundSource.HOSTILE, 1.75F, 0.9F);
    }

    /** Ancient Magic: a high-tier, multi-ring pulse with strong outward knockback. */
    private void castAncientMagic(ServerLevel server, LivingEntity target, int phase) {
        Vec3 center = target.position();
        for (int ring = 1; ring <= 5; ring++) this.drawMagicCircle(server, center, ring * 2.4D, 72);
        server.sendParticles(ParticleTypes.END_ROD, center.x, center.y + 1.0D, center.z,
                130, 2.8D, 1.5D, 2.8D, 0.1D);
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y + 0.3D, center.z,
                2, 0.0D, 0.0D, 0.0D, 0.0D);
        for (Player player : server.getEntitiesOfClass(Player.class, target.getBoundingBox().inflate(12.0D),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator())) {
            player.hurtServer(server, server.damageSources().mobAttack(this), phase == 3 ? 38.0F : 31.0F);
            Vec3 outward = player.position().subtract(center).multiply(1.0D, 0.0D, 1.0D);
            if (outward.lengthSqr() > 0.001D) {
                player.setDeltaMovement(player.getDeltaMovement()
                        .add(outward.normalize().scale(1.35D)).add(0.0D, 0.48D, 0.0D));
            }
        }
        server.playSound(null, target.blockPosition(), ModSounds.ANCIENT_MAGIC, SoundSource.HOSTILE, 2.0F, 0.85F);
    }

    private void drawMagicCircle(ServerLevel server, Vec3 center, double radius, int points) {
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2.0D * i) / points;
            double x = center.x + Math.cos(angle) * radius;
            double z = center.z + Math.sin(angle) * radius;
            server.sendParticles(ParticleTypes.END_ROD, x, center.y + 0.12D, z,
                    1, 0.025D, 0.025D, 0.025D, 0.0D);
        }
    }

    /** Fast five-second pursuit flight followed by a target-directed crash dive. */
    private void tickFlight(ServerLevel server, LivingEntity target) {
        if (this.flightTicks == 0 && !this.diving && this.flightCooldown <= 0 && this.arcaneGolemTicks <= 0) {
            this.flightTicks = 100;
            this.flightCooldown = 300;
            this.getNavigation().stop();
            this.setNoGravity(true);
            server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                    SoundSource.HOSTILE, 1.5F, 0.5F);
        }

        if (this.flightTicks > 0) {
            this.flightTicks--;
            this.setNoGravity(true);
            Vec3 direction = target.position().subtract(this.position());
            direction = new Vec3(direction.x, 0.0D, direction.z);
            if (direction.lengthSqr() > 0.001D) direction = direction.normalize();
            else direction = Vec3.ZERO;
            this.setDeltaMovement(direction.x * 0.48D, 0.25D, direction.z * 0.48D);
            server.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 0.8D, this.getZ(),
                    10, 0.4D, 0.5D, 0.4D, 0.06D);
            if (this.flightTicks == 0) {
                this.diving = true;
                this.diveTicks = 40;
                this.diveTargetX = target.getX();
                this.diveTargetZ = target.getZ();
            }
            return;
        }

        if (this.diving) {
            this.diveTicks--;
            this.setNoGravity(true);
            Vec3 aim = new Vec3(this.diveTargetX - this.getX(), 0.0D,
                    this.diveTargetZ - this.getZ());
            if (aim.lengthSqr() > 0.001D) aim = aim.normalize();
            else aim = Vec3.ZERO;
            this.setDeltaMovement(aim.x * 0.72D, -2.35D, aim.z * 0.72D);
            server.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY(), this.getZ(),
                    18, 0.35D, 0.35D, 0.35D, 0.03D);
            if (this.onGround() || this.diveTicks <= 0) {
                this.diving = false;
                this.setNoGravity(false);
                this.setDeltaMovement(Vec3.ZERO);
                this.crashBlast(server);
            }
        }
    }

    private void crashBlast(ServerLevel server) {
        double radius = this.getPhase() == 3 ? 10.0D : 7.0D;
        this.drawMagicCircle(server, this.position(), radius, 72);
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, this.getX(), this.getY(), this.getZ(),
                2, 0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.WITCH, this.getX(), this.getY() + 0.5D, this.getZ(),
                160, radius * 0.45D, 0.8D, radius * 0.45D, 0.12D);
        for (Player player : server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(radius),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator())) {
            player.hurtServer(server, server.damageSources().mobAttack(this),
                    this.getPhase() == 3 ? 45.0F : 32.0F);
            player.knockback(1.8D, this.getX() - player.getX(), this.getZ() - player.getZ());
        }
        server.playSound(null, this.blockPosition(), ModSounds.MAGIC_HIT_4,
                SoundSource.HOSTILE, 2.0F, 1.0F);
    }


    /** Summons a towering arcane iron golem and rides it while it calls down lightning. */
    private void castArcaneGolem(ServerLevel server, LivingEntity target) {
        if (this.golemCooldown > 0) {
            return;
        }

        IronGolem golem = EntityType.IRON_GOLEM.create(server, EntitySpawnReason.TRIGGERED);
        if (golem == null) {
            return;
        }

        golem.setPos(this.getX(), this.getY(), this.getZ());
        golem.setCustomName(Component.literal("Arcane Golem"));
        golem.setCustomNameVisible(false);
        golem.setPersistenceRequired();
        golem.getAttribute(Attributes.SCALE).setBaseValue(1.65D);
        golem.getAttribute(Attributes.MAX_HEALTH).setBaseValue(260.0D);
        golem.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(30.0D);
        golem.setHealth(golem.getMaxHealth());
        golem.setTarget(target);

        if (!server.addFreshEntity(golem)) {
            return;
        }

        this.arcaneGolem = golem;
        this.arcaneGolemTicks = 360;
        this.golemLightningCooldown = 10;
        this.golemCooldown = 600;
        this.startRiding(golem, true, true);

        this.drawMagicCircle(server, this.position(), 4.0D, 56);
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                this.getX(), this.getY() + 0.5D, this.getZ(), 1,
                0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                golem.getX(), golem.getY() + 2.0D, golem.getZ(), 70,
                1.0D, 1.5D, 1.0D, 0.18D);
        server.playSound(null, golem.blockPosition(), ModSounds.GOLEM_SUMMON,
                SoundSource.HOSTILE, 1.8F, 1.0F);
    }

    private void tickArcaneGolem(ServerLevel server) {
        if (this.arcaneGolem == null) return;

        if (!this.arcaneGolem.isAlive() || this.arcaneGolemTicks <= 0) {
            if (this.getVehicle() == this.arcaneGolem) this.stopRiding();
            this.arcaneGolem.discard();
            this.arcaneGolem = null;
            this.arcaneGolemTicks = 0;
            return;
        }

        this.arcaneGolemTicks--;
        Player aggressor = this.findMostThreateningPlayer(server, 30.0D);
        if (aggressor == null && this.getTarget() instanceof Player player
                && player.isAlive() && !player.isCreative() && !player.isSpectator()) {
            aggressor = player;
        }
        if (aggressor != null) this.arcaneGolem.setTarget(aggressor);

        if (this.golemLightningCooldown > 0) this.golemLightningCooldown--;
        if (this.golemLightningCooldown <= 0) {
            Player victim = aggressor;
            if (victim == null) {
                victim = server.getEntitiesOfClass(Player.class,
                                this.arcaneGolem.getBoundingBox().inflate(30.0D),
                                player -> player.isAlive() && !player.isCreative() && !player.isSpectator())
                        .stream()
                        .min(Comparator.comparingDouble(player -> this.arcaneGolem.distanceToSqr(player)))
                        .orElse(null);
            }

            if (victim != null) {
                this.arcaneGolem.setTarget(victim);
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(server, EntitySpawnReason.TRIGGERED);
                if (bolt != null) {
                    bolt.setPos(victim.getX(), victim.getY(), victim.getZ());
                    bolt.setVisualOnly(true);
                    server.addFreshEntity(bolt);
                }
                victim.hurtServer(server, server.damageSources().mobAttack(this.arcaneGolem), 9.0F);
                server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        victim.getX(), victim.getY() + 1.0D, victim.getZ(), 42,
                        0.5D, 1.0D, 0.5D, 0.2D);
                server.playSound(null, victim.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER,
                        SoundSource.HOSTILE, 0.9F, 1.25F);
            }
            this.golemLightningCooldown = 30;
        }

        if (this.arcaneGolemTicks % 12 == 0) {
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    this.arcaneGolem.getX(), this.arcaneGolem.getY() + 2.0D, this.arcaneGolem.getZ(),
                    10, 0.8D, 1.2D, 0.8D, 0.06D);
        }
    }

    private Player findMostThreateningPlayer(ServerLevel server, double radius) {
        return server.getEntitiesOfClass(Player.class, this.getBoundingBox().inflate(radius),
                        player -> player.isAlive() && !player.isCreative() && !player.isSpectator())
                .stream()
                .max(Comparator.comparingDouble(player ->
                        this.threatScores.getOrDefault(player.getUUID(), 0.0D) * 4.0D
                                - this.arcaneGolem.distanceToSqr(player) * 0.025D
                                - player.getHealth() * 0.25D))
                .orElse(null);
    }

    /** Phase III singularity: pulls nearby players toward a dark magical core. */    /** Phase III singularity: pulls nearby players toward a dark magical core. */
    private void castBlackHole(ServerLevel server, LivingEntity target) {
        Vec3 center = target.position().add(0.0D, 1.0D, 0.0D);
        server.sendParticles(ParticleTypes.PORTAL, center.x, center.y, center.z,
                180, 0.25D, 0.25D, 0.25D, 0.8D);
        server.sendParticles(ParticleTypes.WITCH, center.x, center.y, center.z,
                120, 2.0D, 2.0D, 2.0D, 0.04D);
        for (Player player : server.getEntitiesOfClass(Player.class,
                new AABB(center.x - 12, center.y - 8, center.z - 12,
                        center.x + 12, center.y + 8, center.z + 12),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator())) {
            Vec3 pull = center.subtract(player.position()).normalize().scale(0.35D);
            player.setDeltaMovement(player.getDeltaMovement().add(pull));
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 0, false, true));
            player.hurtServer(server, server.damageSources().mobAttack(this), 6.0F);
        }
        server.playSound(null, target.blockPosition(), ModSounds.BLACKHOLE,
                SoundSource.HOSTILE, 1.7F, 1.0F);
        server.playSound(null, target.blockPosition(), ModSounds.MAGICAL_PULL_EXPLOSION,
                SoundSource.HOSTILE, 1.4F, 1.0F);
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
        if (this.arcaneGolem != null) {
            this.stopRiding();
            this.arcaneGolem.discard();
            this.arcaneGolem = null;
        }
    }
}
