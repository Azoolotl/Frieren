package dev.azoolotl.frieren.command;

import com.mojang.brigadier.CommandDispatcher;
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
    private FrierenCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("frieren")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn").executes(context -> {
                    CommandSourceStack source = context.getSource();
                    ServerLevel level = source.getLevel();
                    Vec3 position = source.getPosition();
                    FrierenEntity boss = ModEntities.FRIEREN.create(level, EntitySpawnReason.COMMAND);
                    if (boss == null) return 0;
                    boss.setPos(position.x + 2.5D, position.y, position.z + 2.5D);
                    boss.setYRot(source.getRotation().y);
                    boss.setXRot(0.0F);
                    boolean spawned = level.addFreshEntity(boss);
                    if (spawned) {
                        source.sendSuccess(() -> Component.literal("Frieren has descended upon the battlefield."), true);
                        return 1;
                    }
                    return 0;
                }))
                .then(Commands.literal("despawn").executes(context -> {
                    CommandSourceStack source = context.getSource();
                    ServerLevel level = source.getLevel();
                    Vec3 position = source.getPosition();
                    AABB area = new AABB(position.x - 256, position.y - 256, position.z - 256,
                            position.x + 256, position.y + 256, position.z + 256);
                    var bosses = level.getEntitiesOfClass(FrierenEntity.class, area);
                    bosses.forEach(FrierenEntity::discard);
                    source.sendSuccess(() -> Component.literal("Removed " + bosses.size() + " Frieren boss(es)."), true);
                    return bosses.size();
                })));
    }
}
