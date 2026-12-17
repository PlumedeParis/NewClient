## 2.5.0
- **SpawnerSeedFinder** (World): finds dungeon and mineshaft spawners from the seed, also in chunks you have never loaded. Type the seed in SeedOreFinder; it is shared
- Dungeons: zombie, skeleton and spider spawners at the exact block. Mineshafts: cave spider spawners (the corridor is exact, the block can be off by one)
- Tested against real generated worlds: 31 of 31 dungeons found at the right block with the right mob
- Seed check on the HUD ("Seed fits this world" / "Wrong seed") and a version warning for servers that are not 1.21.x
- Spawners in chunks you have loaded show as "confirmed"

## 2.4.1
- The updater never installs anything: it shows "ZERØ x.y.z is available" with what's new, and **Go see** opens the GitHub page, **Skip** closes it for now, **Don't show again** hides that version only (the next version asks again)

## 2.4.0
- Update check: ZERØ looks at GitHub when the game starts and tells you when a new version exists
- This "What's new" screen the first time you start a new version
- Client → General → Updates turns update checks off

## 2.3.0
- Much less lag: ZERØ's cost per tick is 3 to 5 times lower, worst stutter 280 ms → about 28 ms
- Chunk re-scans are spread out and only happen for changes that matter
- SusChunk skips empty parts of chunks (11 ms → 0.3 ms per chunk)
- SafeMiner's path search is capped at 0.7 ms per tick

## 2.2.0
- **Base confidence**: one percentage per place with the reasons (89% Base ✔ spawner ✔ 5 storage...)
- Smooth vector font in the GUI, HUD and pop-ups
- Themes: Zero, Midnight, Neon, Ember, Aurora, Gold, Mono, Custom
- A placed spawner no longer makes a base look like a dungeon

## 2.1.0
- X-Ray works with Sodium

## 2.0.0
- Fewer pop-ups: Alerts level (Everything / Important / Minimal) and an Alerts history
- Setup: one click for DonutSMP hunt, 2b2t base hunt, Mining, Looting
- New categories, tidy panels, Reset to defaults, Hide All key
- More accurate BaseFinder
