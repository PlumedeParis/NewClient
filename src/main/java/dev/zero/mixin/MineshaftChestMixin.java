package dev.zero.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.zero.seed.SeedSandbox;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * SpawnerSeedFinder: a mineshaft corridor may place a chest minecart, which vanilla builds from a real server level.
 * In ZERØ's private sandbox there is none: the minecart is skipped while every random number vanilla draws for it is
 * still drawn, so the spawner that comes later in the same corridor lands in the same place. Real worlds are untouched.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces$MineShaftCorridor")
public abstract class MineshaftChestMixin {
	@WrapOperation(method = "createChest", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;getLevel()Lnet/minecraft/server/level/ServerLevel;"))
	private ServerLevel zero$noLevel(WorldGenLevel level, Operation<ServerLevel> original) {
		return level instanceof SeedSandbox ? null : original.call(level);
	}

	@WrapOperation(method = "createChest", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityType;create(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;)Lnet/minecraft/world/entity/Entity;"))
	private Entity zero$noMinecart(EntityType<?> type, Level level, EntitySpawnReason reason, Operation<Entity> original) {
		return level == null ? null : original.call(type, level, reason);
	}

	@WrapOperation(method = "createChest", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/minecart/MinecartChest;setInitialPos(DDD)V"))
	private void zero$noPos(MinecartChest minecart, double x, double y, double z, Operation<Void> original) {
		if (minecart != null) original.call(minecart, x, y, z);
	}

	@WrapOperation(method = "createChest", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/minecart/MinecartChest;setLootTable(Lnet/minecraft/resources/ResourceKey;J)V"))
	private void zero$noLoot(MinecartChest minecart, ResourceKey<LootTable> table, long seed, Operation<Void> original) {
		if (minecart != null) original.call(minecart, table, seed);
	}
}
