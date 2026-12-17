package dev.zero.seed;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.StructureAccess;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import net.minecraft.world.ticks.ProtoChunkTicks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Predicts spawners from the seed alone (Overworld, 1.21.11 world generation).
 * <p>
 * The terrain of a chunk is rebuilt the way the server builds it: vanilla's noise fill (caves
 * and aquifers included) followed by vanilla's cave / canyon carvers. The vanilla dungeon feature
 * and the vanilla mineshaft pieces then run on that terrain, with the same random numbers the
 * server uses, so the same spawners come out. Nothing here touches the real world or the network.
 */
final class SpawnerWorld {
	/** "There are no structures": the noise terrain is generated without structure terrain adaptation. */
	private static final class NoStructures extends StructureManager {
		NoStructures() { super(null, null, null); }

		@Override public List<StructureStart> startsForStructure(ChunkPos pos, java.util.function.Predicate<Structure> filter) { return List.of(); }

		@Override public List<StructureStart> startsForStructure(SectionPos pos, Structure structure) { return List.of(); }

		@Override public StructureStart getStartForStructure(SectionPos pos, Structure structure, StructureAccess access) { return null; }

		@Override public boolean shouldGenerateStructures() { return true; }
	}

	/**
	 * A biome from the seed's own worldgen data (it knows its features and climate) that answers tag questions
	 * from the tags the server sent to the client ("is this biome blocking mineshafts?").
	 */
	private record TaggedBiome(Holder<Biome> base, Set<TagKey<Biome>> tagSet) implements Holder<Biome> {
		@Override public Biome value() { return base.value(); }

		@Override public boolean isBound() { return true; }

		@Override public boolean is(net.minecraft.resources.Identifier id) { return base.is(id); }

		@Override public boolean is(ResourceKey<Biome> key) { return base.is(key); }

		@Override public boolean is(java.util.function.Predicate<ResourceKey<Biome>> predicate) { return base.is(predicate); }

		@Override public boolean is(TagKey<Biome> tag) { return tagSet.contains(tag); }

		@Override public boolean is(Holder<Biome> other) { return other.value() == value(); }

		@Override public Stream<TagKey<Biome>> tags() { return tagSet.stream(); }

		@Override public com.mojang.datafixers.util.Either<ResourceKey<Biome>, Biome> unwrap() { return base.unwrap(); }

		@Override public Optional<ResourceKey<Biome>> unwrapKey() { return base.unwrapKey(); }

		@Override public Kind kind() { return base.kind(); }

		@Override public boolean canSerializeIn(net.minecraft.core.HolderOwner<Biome> owner) { return base.canSerializeIn(owner); }
	}

	private static final boolean DEBUG = Boolean.getBoolean("zero.spawnerDebug");
	private static final int TERRAIN_CACHE = 450;

	/**
	 * Structure sets the structure state may know: none. (It would check every structure's biome tag, and the built-in
	 * worldgen lookup has no tags bound. Only the placement and the seed are needed here.)
	 */
	private static final HolderLookup<StructureSet> NO_SETS = new HolderLookup<>() {
		@Override public Stream<Holder.Reference<StructureSet>> listElements() { return Stream.empty(); }

		@Override public Stream<HolderSet.Named<StructureSet>> listTags() { return Stream.empty(); }

		@Override public Optional<Holder.Reference<StructureSet>> get(ResourceKey<StructureSet> key) { return Optional.empty(); }

		@Override public Optional<HolderSet.Named<StructureSet>> get(TagKey<StructureSet> tag) { return Optional.empty(); }
	};

	private final SeedWorld w;
	private final RegistryAccess registries;
	private final PalettedContainerFactory factory;
	private final LevelHeightAccessor heights;
	private final int minY, height;
	private final StructureManager noStructures = new NoStructures();
	private final ChunkGeneratorStructureState structureState;
	private final StructureSet mineshafts;
	private final List<Holder<Structure>> structureOrder; // registry order, as the server has it
	private final Map<Long, ProtoChunk> terrain = new LinkedHashMap<>(64, 0.75f, true) {
		@Override protected boolean removeEldestEntry(Map.Entry<Long, ProtoChunk> eldest) { return size() > TERRAIN_CACHE; }
	};
	private final Long2ObjectOpenHashMap<BiomeGenerationSettings> carverBiomes = new Long2ObjectOpenHashMap<>();
	private final Set<ResourceKey<Biome>> mineshaftBiomes, mesaBiomes;
	private final Map<ResourceKey<Biome>, TaggedBiome> taggedBiomes = new HashMap<>();
	private final BiomeManager taggedBiomeManager;

	SpawnerWorld(SeedWorld world, RegistryAccess registries, PalettedContainerFactory factory, int minY, int height) {
		this.w = world;
		this.registries = registries;
		this.factory = factory;
		this.minY = minY;
		this.height = height;
		this.heights = LevelHeightAccessor.create(minY, height);
		HolderLookup.Provider lookup = SeedWorld.lookupProvider();
		this.structureState = ChunkGeneratorStructureState.createForNormal(world.randomState, world.seed, world.biomeSource, NO_SETS);
		// where mineshafts may generate: the biome tags the server sent to the client
		this.mineshaftBiomes = biomesOf(BiomeTags.HAS_MINESHAFT);
		this.mesaBiomes = biomesOf(BiomeTags.HAS_MINESHAFT_MESA);
		this.taggedBiomeManager = new BiomeManager((qx, qy, qz) -> tagged(world.biomeManager.getNoiseBiomeAtQuart(qx, qy, qz)), BiomeManager.obfuscateSeed(world.seed));
		this.mineshafts = lookup.lookupOrThrow(Registries.STRUCTURE_SET).getOrThrow(BuiltinStructureSets.MINESHAFTS).value();
		// The server loads structures from the data pack alphabetically; the index of a structure in its
		// generation step is part of the random seed that places it.
		this.structureOrder = lookup.lookupOrThrow(Registries.STRUCTURE).listElements()
			.sorted(Comparator.comparing(h -> h.key().identifier().toString())).map(h -> (Holder<Structure>) h).toList();
	}

	private Holder<Biome> tagged(Holder<Biome> biome) {
		ResourceKey<Biome> key = biome.unwrapKey().orElse(null);
		if (key == null) return biome;
		return taggedBiomes.computeIfAbsent(key, k -> new TaggedBiome(biome,
			registries.lookupOrThrow(Registries.BIOME).get(k).map(h -> h.tags().collect(Collectors.toSet())).orElse(Set.of())));
	}

	private Set<ResourceKey<Biome>> biomesOf(TagKey<Biome> tag) {
		return registries.lookupOrThrow(Registries.BIOME).get(tag)
			.map(set -> set.stream().map(h -> h.unwrapKey().orElse(null)).filter(k -> k != null).collect(Collectors.toSet())).orElse(Set.of());
	}

	// ---------------------------------------------------------------- terrain

	private ProtoChunk terrain(int cx, int cz) {
		long key = ChunkPos.asLong(cx, cz);
		ProtoChunk c = terrain.get(key);
		if (c != null) return c;
		c = new ProtoChunk(new ChunkPos(cx, cz), UpgradeData.EMPTY, heights, factory, null);
		w.generator.fillFromNoise(Blender.empty(), w.randomState, noStructures, c).join();
		carve(c);
		terrain.put(key, c);
		return c;
	}

	/** Same loop as NoiseBasedChunkGenerator#applyCarvers: caves and canyons that start up to 8 chunks away. */
	private void carve(ProtoChunk chunk) {
		NoiseChunk noiseChunk = chunk.getOrCreateNoiseChunk(c -> { throw new IllegalStateException("noise chunk missing"); });
		Aquifer aquifer = noiseChunk.aquifer();
		CarvingContext context = new CarvingContext(w.generator, registries, chunk.getHeightAccessorForGeneration(), noiseChunk, w.randomState, w.settings.value().surfaceRule());
		CarvingMask mask = chunk.getOrCreateCarvingMask();
		WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
		ChunkPos pos = chunk.getPos();
		for (int dx = -8; dx <= 8; dx++)
			for (int dz = -8; dz <= 8; dz++) {
				ChunkPos n = new ChunkPos(pos.x + dx, pos.z + dz);
				BiomeGenerationSettings gs = carverBiomes.get(n.toLong());
				if (gs == null) {
					gs = w.generator.getBiomeGenerationSettings(w.biomeSource.getNoiseBiome(QuartPos.fromBlock(n.getMinBlockX()), 0, QuartPos.fromBlock(n.getMinBlockZ()), w.randomState.sampler()));
					if (carverBiomes.size() > 20000) carverBiomes.clear();
					carverBiomes.put(n.toLong(), gs);
				}
				int i = 0;
				for (Holder<ConfiguredWorldCarver<?>> carver : gs.getCarvers()) {
					ConfiguredWorldCarver<?> cc = carver.value();
					random.setLargeFeatureSeed(w.seed + i, n.x, n.z);
					if (cc.isStartChunk(random)) cc.carve(context, chunk, w.biomeManager::getBiome, random, aquifer, n, mask);
					i++;
				}
			}
	}

	/** A private copy of the 3x3 terrain around a chunk (features are placed into the copy). */
	private ChunkAccess[] region(int cx, int cz) {
		ChunkAccess[] out = new ChunkAccess[9];
		for (int dz = -1; dz <= 1; dz++)
			for (int dx = -1; dx <= 1; dx++) {
				ProtoChunk src = terrain(cx + dx, cz + dz);
				LevelChunkSection[] from = src.getSections(), to = new LevelChunkSection[from.length];
				for (int i = 0; i < from.length; i++) to[i] = from[i].copy();
				out[(dx + 1) + (dz + 1) * 3] = new ProtoChunk(src.getPos(), UpgradeData.EMPTY, to, new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), heights, factory, null);
			}
		return out;
	}

	String biomeIdAtQuart(int qx, int qy, int qz) { return w.biomeIdAtQuart(qx, qy, qz); }

	/** Test hook: the generated terrain of a chunk. */
	ProtoChunk terrainForTest(int cx, int cz) { return terrain(cx, cz); }

	// ---------------------------------------------------------------- structures

	List<String> mineshaftStartsForTest(int radius) {
		List<String> out = new ArrayList<>();
		for (int x = -radius; x <= radius; x++)
			for (int z = -radius; z <= radius; z++) {
				if (!mineshafts.placement().isStructureChunk(structureState, x, z)) continue;
				Start st = mineshaftStart(x, z);
				out.add(x + "," + z + ":" + (st == null ? "none(invalid)" : ((Holder.Reference<Structure>) st.structure()).key().identifier().getPath() + " box " + st.start().getBoundingBox()));
			}
		return out;
	}

	/** Test hook: structure ids of the underground-structures step in the order used for random seeds. */
	List<String> stepOrderForTest() {
		List<String> ids = new ArrayList<>();
		for (Holder<Structure> h : structureOrder)
			if (h.value().step() == GenerationStep.Decoration.UNDERGROUND_STRUCTURES) ids.add(((Holder.Reference<Structure>) h).key().identifier().getPath());
		return ids;
	}

	private int structureIndex(Holder<Structure> structure) {
		GenerationStep.Decoration step = structure.value().step();
		int index = 0;
		for (Holder<Structure> h : structureOrder) {
			if (h.value().step() != step) continue;
			if (h.value() == structure.value()) return index;
			index++;
		}
		return -1;
	}

	private static boolean isMesa(Holder<Structure> structure) {
		return structure instanceof Holder.Reference<Structure> r && r.key().identifier().getPath().contains("mesa");
	}

	/** The mineshaft that starts in this chunk (fresh pieces every time: placing them marks them as used), or null. */
	record Start(StructureStart start, Holder<Structure> structure) {}

	Start mineshaftStart(int x, int z) {
		if (!mineshafts.placement().isStructureChunk(structureState, x, z)) return null;
		List<StructureSet.StructureSelectionEntry> list = new ArrayList<>(mineshafts.structures());
		WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
		random.setLargeFeatureSeed(w.seed, x, z);
		int total = 0;
		for (StructureSet.StructureSelectionEntry e : list) total += e.weight();
		while (!list.isEmpty()) {
			int pick = list.size() == 1 ? 0 : random.nextInt(total);
			int idx = 0;
			if (list.size() > 1) for (StructureSet.StructureSelectionEntry e : list) {
				pick -= e.weight();
				if (pick < 0) break;
				idx++;
			}
			StructureSet.StructureSelectionEntry sel = list.get(Math.min(idx, list.size() - 1));
			Structure structure = sel.structure().value();
			StructureStart start = structure.generate(sel.structure(), Level.OVERWORLD, registries, w.generator, w.biomeSource, w.randomState, null, w.seed,
				new ChunkPos(x, z), 0, heights, biome -> (isMesa(sel.structure()) ? mesaBiomes : mineshaftBiomes).contains(biome.unwrapKey().orElse(null)));
			if (start.isValid()) return new Start(start, sel.structure());
			total -= sel.weight();
			list.remove(Math.min(idx, list.size() - 1));
		}
		return null;
	}

	// ---------------------------------------------------------------- prediction

	List<SpawnerPredictor.Predicted> predict(int cx, int cz, boolean dungeons, boolean mineshaftsOn) {
		ChunkAccess[] region = region(cx, cz);
		SimLevel level = new SimLevel(w.seed, cx, cz, minY, height, region, taggedBiomeManager, new int[0]).proto();
		ChunkAccess center = region[4];
		ChunkPos chunkPos = new ChunkPos(cx, cz);
		BlockPos origin = SectionPos.of(chunkPos, SectionPos.blockToSectionCoord(minY)).origin();
		WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
		long decorationSeed = random.setDecorationSeed(w.seed, origin.getX(), origin.getZ());
		List<SpawnerPredictor.Predicted> out = new ArrayList<>();

		// Vanilla order: the features of the earlier steps (lava lakes, geodes) shape the terrain; in the step
		// "underground structures" the structures (mineshafts) come first, then that step's features (fossils, dungeons).
		Set<BlockPos> mineshaftSpawners = new HashSet<>();
		boolean structuresDone = !mineshaftsOn;
		int structureStep = GenerationStep.Decoration.UNDERGROUND_STRUCTURES.ordinal();
		for (SeedWorld.FeatureTask task : w.decorTasks) {
			if (!structuresDone && task.step() >= structureStep) {
				placeMineshafts(level, random, decorationSeed, chunkPos, center, mineshaftSpawners, out);
				structuresDone = true;
			}
			if (task.dungeon() && !dungeons) continue;
			random.setFeatureSeed(decorationSeed, task.index(), task.step());
			try {
				task.feature().placeWithBiomeCheck(level, w.generator, random, origin);
			} catch (RuntimeException e) {
				if (DEBUG) e.printStackTrace();
			}
		}
		if (!structuresDone) placeMineshafts(level, random, decorationSeed, chunkPos, center, mineshaftSpawners, out);
		if (dungeons)
			for (BlockPos p : spawnersIn(center)) if (!mineshaftSpawners.contains(p)) out.add(new SpawnerPredictor.Predicted(p, SpawnerPredictor.Kind.DUNGEON, mobAt(level, p), true));
		return out;
	}

	/** Places every mineshaft that reaches this chunk and records the cave spider spawners that appear. */
	private void placeMineshafts(SimLevel level, WorldgenRandom random, long decorationSeed, ChunkPos chunkPos, ChunkAccess center,
								 Set<BlockPos> found, List<SpawnerPredictor.Predicted> out) {
		BoundingBox writable = new BoundingBox(chunkPos.getMinBlockX(), minY + 1, chunkPos.getMinBlockZ(), chunkPos.getMinBlockX() + 15, minY + height - 2, chunkPos.getMinBlockZ() + 15);
		for (int dx = -6; dx <= 6; dx++)
			for (int dz = -6; dz <= 6; dz++) {
				Start st = mineshaftStart(chunkPos.x + dx, chunkPos.z + dz);
				if (st == null || !st.start().getBoundingBox().intersects(writable)) continue;
				random.setFeatureSeed(decorationSeed, Math.max(structureIndex(st.structure()), 0), st.structure().value().step().ordinal());
				try {
					st.start().placeInChunk(level, noStructures, w.generator, random, writable, chunkPos);
				} catch (RuntimeException e) {
					if (DEBUG) e.printStackTrace();
					continue; // something the sandbox cannot provide: this mineshaft is skipped
				}
				for (BlockPos p : spawnersIn(center)) {
					if (!found.add(p)) continue;
					out.add(new SpawnerPredictor.Predicted(p, SpawnerPredictor.Kind.MINESHAFT, mobAt(level, p), corridorFitsChunk(st.start(), p, chunkPos)));
				}
			}
	}

	/** True when the whole corridor is inside this chunk: then no other chunk could take the spawner. */
	private static boolean corridorFitsChunk(StructureStart start, BlockPos spawner, ChunkPos chunk) {
		for (StructurePiece piece : start.getPieces()) {
			if (!(piece instanceof MineshaftPieces.MineShaftCorridor) || !piece.getBoundingBox().isInside(spawner)) continue;
			BoundingBox b = piece.getBoundingBox();
			return b.minX() >= chunk.getMinBlockX() && b.maxX() <= chunk.getMaxBlockX() && b.minZ() >= chunk.getMinBlockZ() && b.maxZ() <= chunk.getMaxBlockZ();
		}
		return false;
	}

	private List<BlockPos> spawnersIn(ChunkAccess chunk) {
		List<BlockPos> found = new ArrayList<>();
		LevelChunkSection[] sections = chunk.getSections();
		int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection s = sections[i];
			if (s.hasOnlyAir() || !s.maybeHas(st -> st.is(Blocks.SPAWNER))) continue;
			int by = chunk.getSectionYFromSectionIndex(i) << 4;
			for (int y = 0; y < 16; y++)
				for (int z = 0; z < 16; z++)
					for (int x = 0; x < 16; x++)
						if (s.getBlockState(x, y, z).is(Blocks.SPAWNER)) found.add(new BlockPos(bx + x, by + y, bz + z));
		}
		return found;
	}

	/** "zombie", "skeleton", "spider" or "cave_spider". */
	private String mobAt(SimLevel level, BlockPos pos) {
		try {
			BlockEntity be = level.getBlockEntity(pos);
			if (be == null) return "?";
			CompoundTag tag = be.saveCustomOnly(registries);
			String id = tag.getCompound("SpawnData").flatMap(d -> d.getCompound("entity")).flatMap(e -> e.getString("id")).orElse("?");
			return id.startsWith("minecraft:") ? id.substring(10) : id;
		} catch (RuntimeException e) {
			return "?";
		}
	}
}
