package dev.zero.test;

import dev.zero.seed.SpawnerPredictor;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.GenerationStep;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SpawnerSeedFinder against the real world generator: a world is created with a known seed, ZERØ
 * predicts the spawners from the seed alone, and the result is compared with every spawner the
 * integrated server really generated.
 */
public class SpawnerSeedTest implements FabricClientGameTest {
	private static final String[] SEEDS = {"8675309", "424242"};
	private static final int R = Integer.getInteger("zero.spawnerTestRadius", 12);
	// running totals over all seeds: {dungeon real, predicted, hit, mineshaft real, predicted, hit(<=1 block), certain, certainHit}
	private final int[] sum = new int[8];

	private record Real(BlockPos pos, String mob) {}

	private static void out(String s) { System.out.println("[ZERO-SPAWNER-TEST] " + s); }

	@Override
	public void runTest(ClientGameTestContext ctx) {
		for (String seed : SEEDS) one(ctx, seed);
		out(String.format("ALL SEEDS  dungeons: real %d, predicted %d, right %d  =>  precision %.0f%%, recall %.0f%%", sum[0], sum[1], sum[2], 100.0 * sum[2] / Math.max(1, sum[1]), 100.0 * sum[2] / Math.max(1, sum[0])));
		out(String.format("ALL SEEDS  mineshaft spawners: real %d, predicted %d, within 1 block %d, certain %d (right %d)  =>  recall %.0f%%", sum[3], sum[4], sum[5], sum[6], sum[7], 100.0 * sum[5] / Math.max(1, sum[3])));
		boolean dungeonsOk = sum[1] > 0 && 100.0 * sum[2] / sum[1] >= 90 && 100.0 * sum[2] / Math.max(1, sum[0]) >= 80;
		boolean mineshaftOk = sum[3] == 0 || 100.0 * sum[5] / sum[3] >= 50;
		out((dungeonsOk ? "OK   " : "FAIL ") + "dungeon prediction is accurate");
		out((mineshaftOk ? "OK   " : "FAIL ") + "mineshaft spawner prediction finds the real ones");
	}

	private void one(ClientGameTestContext ctx, String SEED) {
		out("===== seed " + SEED);
		try (TestSingleplayerContext sp = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed(SEED)).create()) {
			ctx.runOnClient(mc -> {
				mc.options.renderDistance().set(2);
				mc.options.simulationDistance().set(2);
			});
			sp.getClientWorld().waitForChunksDownload();
			sp.getServer().runCommand("gamemode spectator @a");

			// ---- 1. the real world: generate the chunks and list their spawners
			List<Real> real = new ArrayList<>();
			long t0 = System.currentTimeMillis();
			for (int cx = -R; cx <= R; cx++) {
				final int x = cx;
				List<Real> row = sp.getServer().computeOnServer(server -> {
					ServerLevel level = server.overworld();
					List<Real> l = new ArrayList<>();
					for (int cz = -R; cz <= R; cz++) {
						LevelChunk c = level.getChunk(x, cz);
						for (BlockEntity be : c.getBlockEntities().values()) {
							if (be.getType() != BlockEntityType.MOB_SPAWNER) continue;
							String id = be.saveCustomOnly(server.registryAccess()).getCompound("SpawnData").flatMap(d -> d.getCompound("entity")).flatMap(e -> e.getString("id")).orElse("?");
							l.add(new Real(be.getBlockPos(), id.replace("minecraft:", "")));
						}
					}
					return l;
				});
				real.addAll(row);
			}
			out("real chunks generated in " + (System.currentTimeMillis() - t0) / 1000 + " s (" + (2 * R + 1) * (2 * R + 1) + " chunks), spawners found: " + real.size());
			Map<String, Integer> byMob = new HashMap<>();
			for (Real r : real) byMob.merge(r.mob(), 1, Integer::sum);
			out("real spawners by mob: " + byMob);

			// structure order the server really uses vs ours
			List<String> serverOrder = sp.getServer().computeOnServer(server -> server.registryAccess().lookupOrThrow(Registries.STRUCTURE).listElements()
				.filter(h -> h.value().step() == GenerationStep.Decoration.UNDERGROUND_STRUCTURES).map(h -> h.key().identifier().getPath()).toList());
			out("server structure order (underground step): " + serverOrder);

			// ---- 2. ZERØ: prediction from the seed only
			SpawnerPredictor p = new SpawnerPredictor();
			ctx.runOnClient(mc -> {
				p.configure(Long.parseLong(SEED), mc.level.registryAccess(), mc.level.palettedContainerFactory(), mc.level.getMinY(), mc.level.getHeight());
				p.setKinds(true, true);
			});
			ctx.waitFor(mc -> p.ready(), 20 * 120);
			out("our structure order: " + p.structureOrderForTest() + (p.structureOrderForTest().equals(serverOrder) ? "  (same)" : "  (DIFFERENT!)"));

			// where the server started mineshafts vs where we think they start
			List<String> realStarts = sp.getServer().computeOnServer(server -> {
				ServerLevel level = server.overworld();
				List<String> l = new ArrayList<>();
				for (int cx = -R; cx <= R; cx++) for (int cz = -R; cz <= R; cz++)
					for (var e : level.getChunk(cx, cz).getAllStarts().entrySet())
						if (e.getValue().isValid() && e.getValue().getChunkPos().x == cx && e.getValue().getChunkPos().z == cz && e.getKey().step() == GenerationStep.Decoration.UNDERGROUND_STRUCTURES)
							l.add(cx + "," + cz + ":" + level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getKey(e.getKey()).getPath() + " box " + e.getValue().getBoundingBox());
				return l;
			});
			out("REAL underground-structure starts: " + realStarts);
			out("OUR mineshaft starts:              " + p.mineshaftStartsForTest(R));

			// terrain fidelity: solid / not solid, against the real chunk (below y=50, where features of the surface do not reach)
			long t1 = System.currentTimeMillis();
			int same = 0, total = 0;
			for (int[] c : new int[][] {{0, 0}, {3, -2}, {-4, 4}}) {
				final int cx = c[0], cz = c[1];
				ChunkAccess ours = p.terrainForTest(cx, cz);
				boolean[] solid = sp.getServer().computeOnServer(server -> {
					LevelChunk rc = server.overworld().getChunk(cx, cz);
					boolean[] a = new boolean[16 * 16 * 110];
					int i = 0;
					for (int y = -60; y < 50; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) a[i++] = rc.getBlockState(new BlockPos(cx * 16 + x, y, cz * 16 + z)).blocksMotion();
					return a;
				});
				int i = 0;
				for (int y = -60; y < 50; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
					boolean o = ours.getBlockState(new BlockPos(cx * 16 + x, y, cz * 16 + z)).blocksMotion();
					if (o == solid[i++]) same++;
					total++;
				}
			}
			out(String.format("terrain from the seed vs the real chunks: %.2f%% of blocks have the same solidity (3 chunks, %d ms)", 100.0 * same / total, System.currentTimeMillis() - t1));

			long t2 = System.currentTimeMillis();
			int inner = R - 1;
			ctx.runOnClient(mc -> {
				for (int cx = -inner; cx <= inner; cx++) for (int cz = -inner; cz <= inner; cz++) p.submit(cx, cz);
			});
			ctx.waitFor(mc -> p.pendingCount() == 0, 20 * 600);
			out("predicted " + (2 * inner + 1) * (2 * inner + 1) + " chunks in " + (System.currentTimeMillis() - t2) / 1000 + " s");

			// ---- 3. compare (only chunks whose real spawners are final: the inner ones)
			Set<Long> innerChunks = new HashSet<>();
			for (int cx = -inner; cx <= inner; cx++) for (int cz = -inner; cz <= inner; cz++) innerChunks.add(ChunkPos.asLong(cx, cz));
			List<SpawnerPredictor.Predicted> predicted = new ArrayList<>();
			for (var e : p.results().entrySet()) predicted.addAll(e.getValue());
			for (SpawnerPredictor.Kind kind : SpawnerPredictor.Kind.values()) {
				List<Real> realOfKind = new ArrayList<>();
				for (Real r : real) {
					boolean cave = r.mob().equals("cave_spider");
					boolean dungeon = r.mob().equals("zombie") || r.mob().equals("skeleton") || r.mob().equals("spider");
					if ((kind == SpawnerPredictor.Kind.MINESHAFT ? cave : dungeon) && innerChunks.contains(ChunkPos.asLong(r.pos()))) realOfKind.add(r);
				}
				List<SpawnerPredictor.Predicted> pk = predicted.stream().filter(x -> x.kind() == kind).toList();
				Set<BlockPos> realPos = new HashSet<>();
				for (Real r : realOfKind) realPos.add(r.pos());
				Map<BlockPos, String> realMob = new HashMap<>();
				for (Real r : realOfKind) realMob.put(r.pos(), r.mob());
				int hitPos = 0, hitMob = 0, certain = 0, certainHit = 0;
				List<String> wrong = new ArrayList<>();
				for (SpawnerPredictor.Predicted x : pk) {
					boolean hit = realPos.contains(x.pos());
					if (hit) hitPos++;
					if (hit && realMob.get(x.pos()).equals(x.mob())) hitMob++;
					if (x.certain()) {
						certain++;
						if (hit) certainHit++;
					}
					if (!hit && wrong.size() < 8) wrong.add(x.pos().toShortString() + " " + x.mob() + (x.certain() ? "" : " (uncertain)"));
				}
				Set<BlockPos> predPos = new HashSet<>();
				for (SpawnerPredictor.Predicted x : pk) predPos.add(x.pos());
				List<String> missed = new ArrayList<>();
				for (Real r : realOfKind) if (!predPos.contains(r.pos()) && missed.size() < 8) missed.add(r.pos().toShortString() + " " + r.mob());
				int near = 0;
				for (Real r : realOfKind) for (SpawnerPredictor.Predicted x : pk) if (x.pos().distManhattan(r.pos()) <= 1) { near++; break; }
				if (kind == SpawnerPredictor.Kind.DUNGEON) { sum[0] += realOfKind.size(); sum[1] += pk.size(); sum[2] += hitMob; }
				else { sum[3] += realOfKind.size(); sum[4] += pk.size(); sum[5] += near; sum[6] += certain; sum[7] += certainHit; }
				out(String.format("%s: real %d | predicted %d | right position %d | right position AND mob %d | certain %d (right %d)",
					kind, realOfKind.size(), pk.size(), hitPos, hitMob, certain, certainHit));
				out(String.format("   precision %.0f%%, recall %.0f%%", pk.isEmpty() ? 0 : 100.0 * hitPos / pk.size(), realOfKind.isEmpty() ? 0 : 100.0 * hitPos / realOfKind.size()));
				if (!wrong.isEmpty()) out("   predicted but not real: " + wrong);
				if (!missed.isEmpty()) out("   real but not predicted: " + missed);
			}
		}
	}
}
