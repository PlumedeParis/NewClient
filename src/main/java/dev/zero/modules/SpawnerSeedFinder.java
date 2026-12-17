package dev.zero.modules;

import dev.zero.hud.Hud;
import dev.zero.module.Category;
import dev.zero.module.Module;
import dev.zero.module.ModuleManager;
import dev.zero.render.Render2D;
import dev.zero.render.Render3D;
import dev.zero.seed.SpawnerPredictor;
import dev.zero.setting.BoolSetting;
import dev.zero.setting.ColorSetting;
import dev.zero.setting.EnumSetting;
import dev.zero.setting.NumberSetting;
import dev.zero.util.ColorUtil;
import dev.zero.util.WorldUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds spawners from the world seed, without having to see them: monster-room dungeons (zombie / skeleton /
 * spider) and mineshaft cave spider spawners, also in chunks you have never loaded.
 * <p>
 * The terrain is rebuilt from the seed (vanilla noise generation, caves included) and vanilla's own dungeon and
 * mineshaft generation runs on it with the server's random numbers. 100% client side: nothing is sent anywhere.
 * Only for 1.21.x worlds: older versions generate differently.
 */
public class SpawnerSeedFinder extends Module {
	public enum Version {
		AUTO("Auto (server)"), RELEASE_1_21("1.21.x"), OTHER("Older (not supported)");

		private final String label;

		Version(String label) { this.label = label; }

		@Override public String toString() { return label; }
	}

	private final EnumSetting<Version> version = add(new EnumSetting<>("Version", "Spawner generation is only reproduced for 1.21.x. Auto warns when the server says it runs something else; 'Older' switches the module off for that server", Version.AUTO));
	private final BoolSetting dungeons = add(new BoolSetting("Dungeons", "Monster rooms: zombie, skeleton and spider spawners with a chest or two", true));
	private final BoolSetting mineshafts = add(new BoolSetting("Mineshafts", "Cave spider spawners in mineshaft corridors (the corridor is exact, the block can be off by one)", true));
	private final NumberSetting radius = add(new NumberSetting("Radius", "Chunks around you to predict (does not need loaded chunks)", 8, 2, 16, 1, " ch"));
	private final BoolSetting possible = add(new BoolSetting("Show Possible", "Mineshaft spawners that sit on a chunk border: the server put them in one of two spots, depending on which chunk it generated first", true));
	private final BoolSetting labels = add(new BoolSetting("Labels", "Name and distance next to each spawner", true));
	private final BoolSetting tracers = add(new BoolSetting("Tracers", "Tracers to the nearest predicted spawners", false));
	private final ColorSetting dungeonColor = add(new ColorSetting("Dungeon Color", "Predicted dungeon spawner", 0xFFFF7A5C, false));
	private final ColorSetting mineshaftColor = add(new ColorSetting("Mineshaft Color", "Predicted mineshaft spawner", 0xFF63D7F0, false));
	private final BoolSetting hud = add(new BoolSetting("HUD", "Prediction status and seed check", true));

	private final SpawnerPredictor predictor = new SpawnerPredictor();
	private int tick, biomeMatch, biomeTotal, drawn, countDungeons, countMineshafts;
	private final it.unimi.dsi.fastutil.longs.LongOpenHashSet biomeChecked = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
	private String lastDim = "";
	private Long lastSeed;
	private String problem;

	public SpawnerSeedFinder() {
		super("SpawnerSeedFinder", "Finds dungeon and mineshaft spawners from the seed (type the seed in SeedOreFinder)", Category.WORLD);
	}

	public SpawnerPredictor predictor() { return predictor; }

	public int drawn() { return drawn; }

	public int biomeMatchPercent() { return biomeTotal == 0 ? -1 : Math.round(100f * biomeMatch / biomeTotal); }

	@Override
	public String getInfo() { return problem != null ? "!" : drawn > 0 ? String.valueOf(drawn) : null; }

	@Override
	protected void onDisable() {
		predictor.unconfigure();
		biomeMatch = biomeTotal = 0;
		biomeChecked.clear();
		drawn = 0;
	}

	@Override
	public void onWorldLeave() {
		lastSeed = null;
		predictor.unconfigure();
		biomeMatch = biomeTotal = 0;
		biomeChecked.clear();
		lastDim = "";
	}

	private static final Pattern MC_VERSION = Pattern.compile("1\\.(\\d{1,2})(?:\\.\\d+)?");

	/** Why predictions would be wrong here (null = fine). */
	private String versionProblem() {
		Version v = version.get();
		if (v == Version.OTHER) return "Version set to older: only 1.21.x is supported";
		if (v == Version.AUTO) {
			ServerData sd = mc.getCurrentServer();
			if (sd != null && sd.version != null) {
				Matcher m = MC_VERSION.matcher(sd.version.getString());
				String found = null;
				while (m.find()) found = m.group(); // a proxy name can come first: the last version number is the game's
				if (found != null && !found.startsWith("1.21")) return "Server says " + found + ": spawners may differ";
			}
		}
		return null;
	}

	@Override
	public void onTick() {
		String dim = WorldUtil.dimensionName(mc.level);
		Long seed = ModuleManager.seedOreFinder.seedValue();
		problem = null;
		if (!dim.equals("overworld")) {
			predictor.unconfigure();
			return;
		}
		if (seed == null) {
			predictor.unconfigure();
			return;
		}
		if (version.get() == Version.OTHER) {
			predictor.unconfigure();
			problem = versionProblem();
			return;
		}
		problem = versionProblem(); // a warning: still predicts
		if (!dim.equals(lastDim) || !seed.equals(lastSeed)) {
			lastDim = dim;
			lastSeed = seed;
			biomeMatch = biomeTotal = 0; // the check belongs to one seed
			biomeChecked.clear();
		}
		predictor.configure(seed, mc.level.registryAccess(), mc.level.palettedContainerFactory(), mc.level.getMinY(), mc.level.getHeight());
		predictor.setKinds(dungeons.get(), mineshafts.get());
		if (!predictor.ready()) return;
		tick++;

		ChunkPos center = mc.player.chunkPosition();
		int r = radius.getInt();
		if (predictor.pendingCount() < 8) {
			int submitted = 0;
			for (int ring = 0; ring <= r && submitted < 4; ring++)
				for (int dx = -ring; dx <= ring && submitted < 4; dx++)
					for (int dz = -ring; dz <= ring && submitted < 4; dz++) {
						if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
						int cx = center.x + dx, cz = center.z + dz;
						long key = ChunkPos.asLong(cx, cz);
						// the real chunk is loaded: its spawners are simply there to see (and SpawnerESP shows them)
						if (predictor.results().containsKey(key) || predictor.isPending(key)) continue;
						predictor.submit(cx, cz);
						submitted++;
					}
		}
		if (tick % 10 == 0) { // counted a few times a second, not every frame
			int d = 0, m = 0;
			for (List<SpawnerPredictor.Predicted> l : predictor.results().values())
				for (SpawnerPredictor.Predicted p : l) if (p.kind() == SpawnerPredictor.Kind.DUNGEON) d++;
				else m++;
			countDungeons = d;
			countMineshafts = m;
		}
		if (tick % 40 == 0) {
			predictor.results().keySet().removeIf(k -> Math.max(Math.abs(ChunkPos.getX(k) - center.x), Math.abs(ChunkPos.getZ(k) - center.z)) > r + 2);
			verifyBiomes();
		}
	}

	/** Seed check that anti-xray cannot touch: the biomes this seed generates against the real biomes of your chunks. */
	private void verifyBiomes() {
		ChunkPos center = mc.player.chunkPosition();
		int r = Math.min(8, mc.options.getEffectiveRenderDistance());
		int qy = Math.max(mc.level.getMinY(), Math.min(mc.level.getMaxY() - 1, mc.level.getSeaLevel())) >> 2;
		for (int cx = center.x - r; cx <= center.x + r; cx++)
			for (int cz = center.z - r; cz <= center.z + r; cz++) {
				long key = ChunkPos.asLong(cx, cz);
				if (biomeChecked.contains(key) || !mc.level.getChunkSource().hasChunk(cx, cz)) continue;
				biomeChecked.add(key);
				for (int i = 0; i < 4; i++) {
					int qx = (cx << 2) + (i & 1) * 2 + 1, qz = (cz << 2) + (i >> 1) * 2 + 1;
					String real = mc.level.getNoiseBiome(qx, qy, qz).unwrapKey().map(k -> k.identifier().toString()).orElse("");
					biomeTotal++;
					if (real.equals(predictor.biomeIdAtQuart(qx, qy, qz))) biomeMatch++;
				}
			}
		if (biomeChecked.size() > 100_000) biomeChecked.clear();
	}

	private static String mobName(String mob) {
		return switch (mob) {
			case "zombie" -> "Zombie";
			case "skeleton" -> "Skeleton";
			case "spider" -> "Spider";
			case "cave_spider" -> "Cave spider";
			default -> "Spawner";
		};
	}

	/** A spawner block within {@code reach} blocks of a predicted position in a loaded chunk, or null. */
	private BlockPos realSpawnerNear(BlockPos pos, int reach) {
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int dx = -reach; dx <= reach; dx++)
			for (int dy = -reach; dy <= reach; dy++)
				for (int dz = -reach; dz <= reach; dz++)
					if (mc.level.getBlockState(m.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz)).is(Blocks.SPAWNER)) return m.immutable();
		return null;
	}

	@Override
	public void onRender3D(float pt) {
		if (!predictor.ready()) return;
		Vec3 cam = WorldUtil.cameraPos();
		int shown = 0;
		List<Vec3> near = new ArrayList<>();
		for (Map.Entry<Long, List<SpawnerPredictor.Predicted>> e : predictor.results().entrySet()) {
			ChunkPos cp = new ChunkPos(e.getKey());
			boolean loaded = mc.level.getChunkSource().hasChunk(cp.x, cp.z);
			for (SpawnerPredictor.Predicted p : e.getValue()) {
				boolean dungeon = p.kind() == SpawnerPredictor.Kind.DUNGEON;
				if (!possible.get() && !p.certain() && !dungeon) continue;
				// A chunk you have loaded shows the truth: keep only what is really there, at its real position.
				BlockPos at = p.pos();
				boolean confirmed = false;
				if (loaded) {
					at = realSpawnerNear(p.pos(), dungeon ? 0 : 2);
					if (at == null) continue;
					confirmed = true;
				}
				int color = dungeon ? dungeonColor.get() : mineshaftColor.get();
				// dungeon spawners are exact; a mineshaft spawner is somewhere around the marked block
				AABB box = dungeon || confirmed ? new AABB(at).inflate(0.05) : new AABB(at).inflate(1.0);
				float strength = confirmed || p.certain() ? 1f : 0.65f;
				Vec3 c = Vec3.atCenterOf(at);
				double d = cam.distanceTo(c);
				Render3D.box(box, ColorUtil.withAlpha(color, (int) (60 * strength)), ColorUtil.withAlpha(color, (int) (240 * strength)), dungeon ? 2f : 1.6f, true);
				String name = mobName(p.mob()) + (dungeon ? " dungeon" : " spawner (mineshaft)");
				String tag = confirmed ? " \u2714" : dungeon ? "" : p.certain() ? " \u2248" : " ?";
				if (Render3D.look(box)) Render3D.lookText(name + (confirmed ? " \u00B7 confirmed" : dungeon ? " \u00B7 predicted" : " \u00B7 predicted, " + (p.certain() ? "within a block or two" : "one of two spots")), color);
				if (labels.get() && d < 160) Render3D.label(c.add(0, dungeon ? 0.9 : 1.6, 0), name + tag + " \u00A77" + WorldUtil.distance(d), color, 1f);
				near.add(c);
				shown++;
			}
		}
		drawn = shown;
		if (tracers.get()) {
			near.sort((a, b) -> Double.compare(a.distanceToSqr(cam), b.distanceToSqr(cam)));
			for (int i = 0; i < Math.min(5, near.size()); i++) Render3D.tracer(near.get(i), ColorUtil.withAlpha(dungeonColor.get(), 190), 1.4f);
		}
	}

	@Override
	public void onRender2D(GuiGraphics g, float pt) {
		if (!hud.get()) return;
		String line1, line2 = null, line3 = null;
		Long seed = ModuleManager.seedOreFinder.seedValue();
		String dim = WorldUtil.dimensionName(mc.level);
		if (seed == null) {
			line1 = "Spawner Seeds: no seed";
			line2 = "Type the seed in SeedOreFinder";
		} else if (!dim.equals("overworld")) {
			line1 = "Spawner Seeds";
			line2 = "Overworld only";
		} else if (version.get() == Version.OTHER) {
			line1 = "Spawner Seeds: off";
			line2 = problem;
		} else if (!predictor.ready()) {
			line1 = "Spawner Seeds";
			line2 = predictor.status();
		} else {
			int d = countDungeons, m = countMineshafts;
			line1 = "Spawner Seeds  \u00A77" + (d + m) + " predicted" + (predictor.pendingCount() > 0 ? " \u00A78(working)" : "");
			line2 = "\u00A77Dungeons \u00A7f" + d + "\u00A77  \u2022  Mineshafts \u00A7f" + m;
			if (problem != null) line3 = "\u00A7e\u26A0 " + problem;
			else if (biomeTotal >= 8) {
				int bp = Math.round(100f * biomeMatch / biomeTotal);
				line3 = bp >= 75 ? "\u00A7aSeed fits this world \u2714" : bp < 40 ? "\u00A7cWrong seed for this world" : "\u00A7eMixed: old and new chunks around you";
			}
		}
		int w = Math.max(Render2D.width(line1), Math.max(line2 == null ? 0 : Render2D.width(line2), line3 == null ? 0 : Render2D.width(line3))) + 14;
		int h = line3 != null ? 36 : line2 != null ? 26 : 16;
		int[] pos = Hud.slot("Spawner seeds", w, h);
		Render2D.roundedRect(g, pos[0], pos[1], w, h, 5, 0xC8101016);
		Render2D.rect(g, pos[0], pos[1] + 4, 2, h - 8, dungeonColor.get());
		Render2D.text(g, line1, pos[0] + 7, pos[1] + 4, 0xFFFFFFFF, false);
		if (line2 != null) Render2D.text(g, line2, pos[0] + 7, pos[1] + 14, 0xFFB4B4C8, false);
		if (line3 != null) Render2D.text(g, line3, pos[0] + 7, pos[1] + 24, 0xFFB4B4C8, false);
	}

	/** Predictions around the player (in-game test). */
	public List<SpawnerPredictor.Predicted> snapshot() {
		List<SpawnerPredictor.Predicted> out = new ArrayList<>();
		for (List<SpawnerPredictor.Predicted> l : predictor.results().values()) out.addAll(l);
		return out;
	}

	/** Everything inside the radius has been predicted. */
	public boolean idle() {
		int r = radius.getInt();
		return predictor.ready() && predictor.pendingCount() == 0 && predictor.results().size() >= (2 * r + 1) * (2 * r + 1);
	}

	public String warning() { return problem; }
}
