package dev.zero.test;

import dev.zero.module.ModuleManager;
import dev.zero.seed.SpawnerPredictor;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/** The SpawnerSeedFinder module in a real world: needs only the seed, shows spawners in chunks the game has not loaded. */
public class SpawnerModuleTest implements FabricClientGameTest {
	private static final String SEED = "8675309";

	private static void check(boolean ok, String what) {
		System.out.println("[ZERO-SPAWNERMOD-TEST] " + (ok ? "OK   " : "FAIL ") + what);
	}

	@Override
	public void runTest(ClientGameTestContext ctx) {
		try (TestSingleplayerContext sp = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed(SEED)).create()) {
			ctx.runOnClient(mc -> {
				mc.options.renderDistance().set(3);
				mc.options.simulationDistance().set(3);
				for (var m : ModuleManager.all()) m.setEnabled(false);
				ModuleManager.seedOreFinder.setSeedText(""); // earlier tests leave their seed behind
			});
			sp.getClientWorld().waitForChunksDownload();
			sp.getServer().runCommand("gamemode spectator @a");
			sp.getServer().runCommand("tp @a 0 40 0");
			ctx.waitTicks(40);

			// no seed -> nothing, with a clear message
			ctx.runOnClient(mc -> ModuleManager.spawnerSeedFinder.setEnabled(true));
			ctx.waitTicks(20);
			check(ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.snapshot().isEmpty() && !ModuleManager.spawnerSeedFinder.predictor().ready()), "no seed: no predictions");
			ctx.takeScreenshot("spawner_noseed");

			// the seed is typed in SeedOreFinder (shared)
			ctx.runOnClient(mc -> {
				ModuleManager.seedOreFinder.setSeedText(SEED);
				for (var st : ModuleManager.spawnerSeedFinder.getSettings()) if (st.getName().equals("Radius")) ((dev.zero.setting.NumberSetting) st).set(14.0);
			});
			ctx.waitFor(mc -> ModuleManager.spawnerSeedFinder.idle(), 20 * 240);
			ctx.waitTicks(60);
			ctx.waitFor(mc -> ModuleManager.spawnerSeedFinder.idle(), 20 * 240);
			List<SpawnerPredictor.Predicted> all = ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.snapshot());
			long dungeons = all.stream().filter(p -> p.kind() == SpawnerPredictor.Kind.DUNGEON).count();
			check(!all.isEmpty(), "predictions from the shared seed: " + all.size() + " (" + dungeons + " dungeons)");

			// they are in chunks the client has NOT loaded, and they are real on the server
			int unloaded = 0, real = 0, dung = 0, dungReal = 0;
			for (SpawnerPredictor.Predicted p : all) {
				ChunkPos cp = new ChunkPos(p.pos());
				boolean loaded = ctx.computeOnClient(mc -> mc.level.getChunkSource().hasChunk(cp.x, cp.z));
				if (!loaded) unloaded++;
			}
			List<BlockPos> dungeonPos = all.stream().filter(p -> p.kind() == SpawnerPredictor.Kind.DUNGEON).map(SpawnerPredictor.Predicted::pos).toList();
			int[] r = sp.getServer().computeOnServer(server -> {
				ServerLevel level = server.overworld();
				int hit = 0;
				for (BlockPos p : dungeonPos) if (level.getBlockState(p).is(Blocks.SPAWNER)) hit++;
				return new int[] {hit};
			});
			check(unloaded >= all.size() * 0.8, "predictions are in chunks the game has not loaded: " + unloaded + " of " + all.size());
			check(!dungeonPos.isEmpty() && r[0] >= dungeonPos.size() * 0.9, "predicted dungeon spawners really exist in the real world: " + r[0] + " of " + dungeonPos.size());
			int drawn = ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.drawn());

			// go and look at one: fly next to it and look at it
			if (!dungeonPos.isEmpty()) {
				BlockPos t = dungeonPos.get(0);
				sp.getServer().runCommand("tp @a " + (t.getX() + 5) + " " + (t.getY() + 2) + " " + (t.getZ() + 5) + " 135 20");
				ctx.waitTicks(80);
				ctx.takeScreenshot("spawner_dungeon");
				sp.getServer().runCommand("tp @a " + (t.getX() + 12) + " " + (t.getY() + 6) + " " + (t.getZ() + 12) + " 135 25");
				ctx.waitTicks(40);
				check(ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.drawn()) > 0, "predicted spawners are drawn (" + ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.drawn()) + ")");
				// once the chunk is loaded: still drawn, now as confirmed
				ctx.takeScreenshot("spawner_confirmed");
			}

			// a wrong seed gives a clear warning through the biome check
			ctx.runOnClient(mc -> ModuleManager.seedOreFinder.setSeedText("12345"));
			sp.getServer().runCommand("tp @a 0 90 0 0 20");
			ctx.waitTicks(200);
			ctx.takeScreenshot("spawner_wrong_seed");
			int bio = ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.biomeMatchPercent());
			check(bio >= 0 && bio < 40, "wrong seed: biome check says so (" + bio + "%)");
			ctx.runOnClient(mc -> ModuleManager.seedOreFinder.setSeedText(SEED));
			ctx.waitTicks(200);
			ctx.takeScreenshot("spawner_right_seed");
			int bio2 = ctx.computeOnClient(mc -> ModuleManager.spawnerSeedFinder.biomeMatchPercent());
			check(bio2 >= 85, "right seed: biome check agrees (" + bio2 + "%)");
			ctx.runOnClient(mc -> ModuleManager.spawnerSeedFinder.setEnabled(false));
		}
	}
}
