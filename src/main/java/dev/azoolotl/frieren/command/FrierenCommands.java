package dev.azoolotl.frieren.command;

import com.mojang.brigadier.CommandDispatcher;
import dev.azoolotl.frieren.entity.FernEntity;
import dev.azoolotl.frieren.entity.FrierenEntity;
import dev.azoolotl.frieren.entity.ModEntities;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class FrierenCommands {
    private FrierenCommands() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                registerCommands(dispatcher));
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("frieren")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn").executes(context -> spawnFrieren(context.getSource())))
                .then(Commands.literal("duo").executes(context -> {
                    int spawned = spawnFrieren(context.getSource());
                    spawned += spawnFern(context.getSource(), false, 1.7D, 0.0D);
                    context.getSource().sendSuccess(() -> Component.literal(
                            "Frieren and Fern have entered the battlefield together."), true);
                    return spawned;
                }))
                .then(Commands.literal("despawn").executes(context -> {
                    CommandSourceStack source = context.getSource();
                    Vec3 p = source.getPosition();
                    AABB area = new AABB(p.x - 256, p.y - 256, p.z - 256,
                            p.x + 256, p.y + 256, p.z + 256);
                    var bosses = source.getLevel().getEntitiesOfClass(FrierenEntity.class, area);
                    bosses.forEach(FrierenEntity::discard);
                    source.sendSuccess(() -> Component.literal("Removed " + bosses.size() + " Frieren boss(es)."), true);
                    return bosses.size();
                })));

        dispatcher.register(Commands.literal("fern")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn").executes(context ->
                        spawnFern(context.getSource(), false, 2.5D, 2.5D)))
                .then(Commands.literal("companion").executes(context ->
                        spawnFern(context.getSource(), true, 1.5D, 0.0D)))
                .then(Commands.literal("despawn").executes(context -> {
                    CommandSourceStack source = context.getSource();
                    Vec3 p = source.getPosition();
                    AABB area = new AABB(p.x - 256, p.y - 256, p.z - 256,
                            p.x + 256, p.y + 256, p.z + 256);
                    var fern = source.getLevel().getEntitiesOfClass(FernEntity.class, area);
                    fern.forEach(FernEntity::discard);
                    source.sendSuccess(() -> Component.literal("Removed " + fern.size() + " Fern(s)."), true);
                    return fern.size();
                })));
    }

    private static int spawnFrieren(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 p = source.getPosition();
        FrierenEntity boss = ModEntities.FRIEREN.create(level, EntitySpawnReason.COMMAND);
        if (boss == null) return 0;
        boss.setPos(p.x + 2.5D, p.y, p.z + 2.5D);
        boss.setYRot(source.getRotation().y);
        boss.setXRot(0.0F);
        return level.addFreshEntity(boss) ? 1 : 0;
    }

    private static int spawnFern(CommandSourceStack source, boolean companion, double xOffset, double zOffset) {
        ServerLevel level = source.getLevel();
        Vec3 p = source.getPosition();
        FernEntity fern = ModEntities.FERN.create(level, EntitySpawnReason.COMMAND);
        if (fern == null) return 0;
        fern.setPos(p.x + xOffset, p.y, p.z + zOffset);
        fern.setYRot(source.getRotation().y);
        fern.setCompanionMode(companion);
        if (level.addFreshEntity(fern)) {
            source.sendSuccess(() -> Component.literal(companion
                    ? "Fern joined Frieren as a companion."
                    : "Fern, the First-Class Mage, has arrived."), true);
            return 1;
        }
        return 0;
    }
}
