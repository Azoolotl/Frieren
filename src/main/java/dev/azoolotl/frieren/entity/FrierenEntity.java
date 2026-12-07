package dev.azoolotl.frieren.entity;

import dev.azoolotl.frieren.item.ModItems;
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
import java.util.List;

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
                .add(Attributes.MOVEMENT_SPEED, 0.34D)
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
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }

        this.getLookControl().setLookAt(target, 35.0F, 35.0F);
        int phase = this.getPhase();
        double distanceSquared = this.distanceToSqr(target);

        if (this.spellCooldown > 0) {
            this.spellCooldown--;
        }
        if (this.flightCooldown > 0) this.flightCooldown--;
        if (this.blackHoleCooldown > 0) this.blackHoleCooldown--;
        if (this.golemCooldown > 0) this.golemCooldown--;
        this.tickArcaneGolem(server);
        this.tickFlight(server);
        if (this.spellCooldown <= 0 && this.flightTicks == 0 && !this.diving) {
            this.chooseSpell(server, target, phase);
            this.spellCooldown = phase == 3 ? 42 : phase == 2 ? 48 : 55;
        }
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
        int roll = this.random.nextInt(phase == 3 ? 7 : 6);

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
            default -> this.castUnsealedMana(server, target);
        }
    }

    /** Standard Zoltraak: a fast, direct magical beam. */
    private void castZoltraak(ServerLevel server, LivingEntity target, int phase) {
        Vec3 start = this.getEyePosition();
        Vec3 end = target.getEyePosition();
        this.drawBeam(server, start, end, 0.0D);

        float damage = phase == 3 ? 30.0F : phase == 2 ? 24.0F : 18.0F;
        target.hurtServer(server, server.damageSources().mobAttack(this), damage);
        server.sendParticles(ParticleTypes.END_ROD, end.x, end.y, end.z, 12,
                0.16D, 0.16D, 0.16D, 0.035D);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.4F, 0.72F);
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

        server.playSound(null, target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE, 1.55F, 0.78F);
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

        server.playSound(null, target.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.25F, 0.55F);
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

        server.playSound(null, target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE, 2.0F, 0.55F);
        server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.8F, 0.45F);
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

    /** Five-second levitation followed by a plunging magical impact. */
    private void tickFlight(ServerLevel server) {
        if (this.flightTicks == 0 && !this.diving && this.flightCooldown <= 0 && this.arcaneGolemTicks <= 0) {
            this.flightTicks = 100;
            this.flightCooldown = 300;
            this.setNoGravity(true);
            server.playSound(null, this.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                    SoundSource.HOSTILE, 1.5F, 0.5F);
        }
        if (this.flightTicks > 0) {
            this.flightTicks--;
            this.setNoGravity(true);
            this.setDeltaMovement(this.getDeltaMovement().multiply(0.65D, 0.0D, 0.65D).add(0.0D, 0.12D, 0.0D));
            server.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 0.8D, this.getZ(),
                    6, 0.35D, 0.45D, 0.35D, 0.04D);
            if (this.flightTicks == 0) {
                this.diving = true;
                this.diveTicks = 50;
            }
            return;
        }
        if (this.diving) {
            this.diveTicks--;
            this.setNoGravity(true);
            this.setDeltaMovement(0.0D, -1.35D, 0.0D);
            server.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY(), this.getZ(),
                    12, 0.35D, 0.25D, 0.35D, 0.02D);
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
        server.playSound(null, this.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE, 2.0F, 0.65F);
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
        this.golemLightningCooldown = 30;
        this.golemCooldown = 600;
        this.startRiding(golem, true, true);

        this.drawMagicCircle(server, this.position(), 4.0D, 56);
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                this.getX(), this.getY() + 0.5D, this.getZ(), 1,
                0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                golem.getX(), golem.getY() + 2.0D, golem.getZ(), 70,
                1.0D, 1.5D, 1.0D, 0.18D);
        server.playSound(null, golem.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                SoundSource.HOSTILE, 1.8F, 0.45F);
    }

    private void tickArcaneGolem(ServerLevel server) {
        if (this.arcaneGolem == null) {
            return;
        }

        if (!this.arcaneGolem.isAlive() || this.arcaneGolemTicks <= 0) {
            if (this.getVehicle() == this.arcaneGolem) {
                this.stopRiding();
            }
            this.arcaneGolem.discard();
            this.arcaneGolem = null;
            this.arcaneGolemTicks = 0;
            return;
        }

        this.arcaneGolemTicks--;
        if (this.arcaneGolem.getTarget() == null || !this.arcaneGolem.getTarget().isAlive()) {
            LivingEntity target = this.getTarget();
            if (target != null && target.isAlive()) {
                this.arcaneGolem.setTarget(target);
            }
        }

        if (this.golemLightningCooldown > 0) {
            this.golemLightningCooldown--;
        }
        if (this.golemLightningCooldown <= 0) {
            Player victim = server.getEntitiesOfClass(Player.class,
                            this.arcaneGolem.getBoundingBox().inflate(32.0D),
                            player -> player.isAlive() && !player.isCreative() && !player.isSpectator())
                    .stream()
                    .min(Comparator.comparingDouble(this.arcaneGolem::distanceToSqr))
                    .orElse(null);

            if (victim != null) {
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(server, EntitySpawnReason.TRIGGERED);
                if (bolt != null) {
                    bolt.setPos(victim.getX(), victim.getY(), victim.getZ());
                    bolt.setVisualOnly(true);
                    server.addFreshEntity(bolt);
                    victim.hurtServer(server, server.damageSources().mobAttack(this), 12.0F);
                    server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                            victim.getX(), victim.getY() + 1.0D, victim.getZ(), 32,
                            0.45D, 0.9D, 0.45D, 0.18D);
                }
            }
            this.golemLightningCooldown = 55;
        }

        if (this.arcaneGolemTicks % 12 == 0) {
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    this.arcaneGolem.getX(), this.arcaneGolem.getY() + 2.0D, this.arcaneGolem.getZ(),
                    10, 0.8D, 1.2D, 0.8D, 0.06D);
        }
    }

    /** Phase III singularity: pulls nearby players toward a dark magical core. */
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
            Vec3 pull = center.subtract(player.position()).normalize().scale(1.15D);
            player.setDeltaMovement(player.getDeltaMovement().add(pull));
            player.hurtServer(server, server.damageSources().mobAttack(this), 18.0F);
        }
        server.playSound(null, target.blockPosition(), SoundEvents.WITHER_SPAWN,
                SoundSource.HOSTILE, 1.7F, 0.7F);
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
