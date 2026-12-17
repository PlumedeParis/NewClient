package dev.zero.seed;

import dev.zero.ZeroClient;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.PalettedContainerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Background spawner prediction from the seed (Overworld). One low-priority worker thread. */
public final class SpawnerPredictor {
	public enum Kind { DUNGEON, MINESHAFT }

	/** certain = the only place this spawner can be; otherwise it depends on which neighbouring chunk the server generated first. */
	public record Predicted(BlockPos pos, Kind kind, String mob, boolean certain) {}

	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ZERØ spawner predictor");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private final Map<Long, List<Predicted>> results = new ConcurrentHashMap<>();
	private final Set<Long> pending = ConcurrentHashMap.newKeySet();
	private final AtomicInteger worldGen = new AtomicInteger(); // bumped when the seed changes
	private final AtomicInteger generation = new AtomicInteger(); // bumped whenever results must be forgotten
	private volatile SpawnerWorld world;
	private volatile String status = "Enter a seed";
	private long seed;
	private int minY, height;
	private boolean configured, dungeons, mineshafts;

	public Map<Long, List<Predicted>> results() { return results; }

	public String status() { return status; }

	public boolean ready() { return world != null; }

	public int pendingCount() { return pending.size(); }

	public boolean isPending(long key) { return pending.contains(key); }

	/** (Re)configures for a seed. Builds the world generation data in the background. */
	public void configure(long seed, RegistryAccess registries, PalettedContainerFactory factory, int minY, int height) {
		if (configured && seed == this.seed && minY == this.minY && height == this.height) return;
		this.seed = seed;
		this.minY = minY;
		this.height = height;
		this.configured = true;
		worldGen.incrementAndGet();
		reset();
		world = null;
		status = "Building world generation...";
		int gen = worldGen.get();
		worker.execute(() -> {
			try {
				long t0 = System.currentTimeMillis();
				SpawnerWorld w = new SpawnerWorld(SeedWorld.create(seed, false, minY, height), registries, factory, minY, height);
				ZeroClient.LOGGER.info("Spawner world ready in {} ms", System.currentTimeMillis() - t0);
				if (worldGen.get() == gen) {
					world = w;
					status = "Ready";
				}
			} catch (Throwable t) {
				ZeroClient.LOGGER.error("Spawner world setup failed", t);
				status = "Error: " + t.getClass().getSimpleName();
			}
		});
	}

	public void unconfigure() {
		if (!configured && world == null && results.isEmpty()) return;
		configured = false;
		worldGen.incrementAndGet();
		world = null;
		reset();
		status = "Enter a seed";
	}

	public void reset() {
		generation.incrementAndGet();
		results.clear();
		pending.clear();
	}

	/** Which kinds are predicted; changing them forgets the results. */
	public void setKinds(boolean dungeons, boolean mineshafts) {
		if (dungeons == this.dungeons && mineshafts == this.mineshafts) return;
		this.dungeons = dungeons;
		this.mineshafts = mineshafts;
		reset();
	}

	public void forget(long key) { results.remove(key); }

	/** Queues one chunk. */
	public void submit(int cx, int cz) {
		SpawnerWorld w = world;
		if (w == null) return;
		long key = ChunkPos.asLong(cx, cz);
		if (!pending.add(key)) return;
		int gen = generation.get();
		boolean d = dungeons, m = mineshafts;
		worker.execute(() -> {
			try {
				if (generation.get() != gen) return;
				List<Predicted> out = w.predict(cx, cz, d, m);
				if (generation.get() == gen) results.put(key, List.copyOf(out));
			} catch (Throwable t) {
				ZeroClient.LOGGER.warn("Spawner prediction failed for chunk {} {}", cx, cz, t);
				if (generation.get() == gen) results.put(key, List.of());
			} finally {
				pending.remove(key);
			}
		});
	}

	/** Biome the seed generates at a quart position (4x4x4 cell), for the "does this seed fit this world" check. */
	public String biomeIdAtQuart(int qx, int qy, int qz) {
		SpawnerWorld w = world;
		return w == null ? "?" : w.biomeIdAtQuart(qx, qy, qz);
	}

	/** Test hook: terrain of a chunk as generated from the seed. */
	public net.minecraft.world.level.chunk.ChunkAccess terrainForTest(int cx, int cz) {
		try {
			return worker.submit(() -> world.terrainForTest(cx, cz)).get();
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	/** Test hook: chunks (in a square around 0,0) where a mineshaft starts according to the seed, as "x,z:structure:valid". */
	public List<String> mineshaftStartsForTest(int radius) {
		try {
			return worker.submit(() -> world.mineshaftStartsForTest(radius)).get();
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	/** Test hook: the structure order used for random seeds, "path:index" per structure of the underground-structures step. */
	public List<String> structureOrderForTest() {
		return world == null ? List.of() : world.stepOrderForTest();
	}
}
