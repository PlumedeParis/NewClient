# ZERØ

A **strictly client-side** utility client for **Fabric 1.21.11**, made for finding ores and locating bases on anarchy servers like 2b2t.

> **Zero server interaction.** ZERØ never sends a packet, never registers a network channel and never interacts with the server.
> It only reads what the server already sends to every client (chunks, entities, tab list) and draws on your screen.
>
> The only internet connection ZERØ makes is the optional **update check** to github.com (this project's releases): it reads one small file and tells you if a new version exists; it never downloads or installs anything. It never talks to the server you play on, so no anticheat can see it, and you can turn it off (Client → General → Updates: Off).

## Download

**[⬇ Latest ZERØ jar](https://github.com/PlumedeParis/NewClient/releases/latest)**: built automatically by GitHub Actions on every push.

Install: **Fabric Loader** (0.17+) and **Fabric API** for **1.21.11**, put the `zero-x.y.z.jar` in `.minecraft/mods`, then press **Right Shift** in game.

![ZERØ in game: StorageESP, BaseFinder, SusChunk, BlockESP seen from Freecam](docs/overview.png)

## Modules

| Module | Category | What it does |
|---|---|---|
| **BlockESP** | Render | Highlights chosen blocks through walls: per-block colors, box/outline/fill, tracers, labels. Searchable block picker with presets. **Exposed Only** mode ignores anti-xray fake ores. |
| **StorageESP** | Render | Chests (double chests merged), trapped chests, ender chests, shulkers in their dye color, barrels, hoppers, furnaces, dispensers, brewing stands, chest minecarts / chest boats. Per-type colors, tracers and per-chunk "N storage" counts. |
| **Fullbright** | Render | See in the dark: raises your local lightmap like night vision (Strength setting). No potion effect, nothing sent. |
| **XRay** | Render | Hides everything except your chosen blocks, with fullbright. Works with vanilla, Fabric API's renderer and Sodium. See the anti-xray note below. |
| **SpawnerESP** | Render | Every mob spawner and trial spawner through walls, colored by mob type (zombie, skeleton, blaze, pig...), with labels, tracers and an optional 16-block activation-range box. |
| **Crosshair** | Render | Custom pixel crosshair with an editor: paint on a 15x15 grid (left paint / right erase), mirror X/Y, 7 presets, color swatches, outline, scale, target color and attack-cooldown bar. Live preview on light and dark backgrounds. |
| **Freecam** | Render | Moves only the camera. Your player stays still and sends exactly what an idle player sends. Attack, use and pick-block are blocked while it is on. |
| **PlayerDetector** | Misc | Visual-range alerts, friends, radar HUD, ESP and nametags, logout spots, join/leave alerts, encounter log. |

![Crosshair editor](docs/crosshair_editor.png)

### World

| Module | What it does |
|---|---|
| **SeedOreFinder** | Type the world seed and ZERØ predicts ores (diamonds, debris, emeralds, gold, iron, redstone, lapis, copper, coal, quartz). It runs Minecraft 1.21.11's **own ore generation code** locally, from the seed, against a private copy of the terrain you have loaded. Predictions are shown as **holograms** (a see-through copy of the real ore block, visible through walls) everywhere in the radius, **including chunks you have not loaded or cannot see**. An **Ore Type** option shows normal ores, deepslate ores or both. A live **seed match %** compares predictions with ores you can actually see, so you know immediately whether the seed works on that server. |
| **SafeMiner** | Draws a mining route to the ores you choose, shaped to look like normal mining: straight 1x2 **branch tunnels on a strip-mine grid**, ores reached **from the side** of a tunnel (never by digging straight at them), staying on one Y level, avoiding lava, water and gravel. Targets come from SeedOreFinder predictions and/or real exposed ores. The HUD gives plain directions ("Dig 8 East (ahead), then left"), blocks left to dig, and a **pace monitor** that warns when you mine too fast or too many ores compared to stone. It only draws: you mine it yourself. |

![SafeMiner route](docs/safe_miner.png)

**Measured accuracy** (automated test against the real world generator, inner 3×3 chunks):

| Ore | Precision | Recall |
|---|---|---|
| Diamonds | 100% | 100% |
| Redstone | 100% | 100% |
| Ancient debris | 100% | 100% |
| Nether gold | 99.8% | 100% |
| Iron | 100% | 90.6% |

**Limits (important):** it only works if the server uses vanilla ore generation with that exact seed. Many Paper servers randomize ore "feature seeds" precisely to stop seed-based finders; if that is the case the seed match % will stay near 0% and no client can fix it. It also only matches chunks generated in 1.18+ (not 2b2t's old 1.12 chunks). Predictions in unloaded chunks use estimated terrain and are less precise (shown with `~`).

| **SpawnerSeedFinder** | Finds **spawners from the seed**, also in chunks you have not loaded or cannot see: monster-room **dungeons** (zombie / skeleton / spider) at the exact block, and **mineshaft** cave spider spawners (the corridor is exact; the block can be off by one, and a spawner on a chunk border is shown as "one of two spots"). It rebuilds the terrain from the seed the way the server does (noise terrain and caves) and runs vanilla's own dungeon and mineshaft generation on it with the server's random numbers. The seed is the one typed in SeedOreFinder. Spawners in chunks you have loaded are checked against what is really there (✔ confirmed). The HUD checks the seed against your biomes and warns for servers that are not 1.21.x (older versions generate differently, so they are not supported). |

**Measured accuracy of SpawnerSeedFinder** (automated test: two seeds, 1,682 real chunks generated by the real world generator, prediction from the seed alone):

| | Real | Predicted | Right |
|---|---|---|---|
| Dungeon spawners | 31 | 32 | 31 (exact block and mob) |
| Mineshaft spawners | 14 | 22 | 13 within one block |

![SpawnerSeedFinder](docs/spawner_seed.png)

### Hunt (base finding, DonutSMP-style techniques)

| Module | Technique |
|---|---|
| **BaseFinder** | Player-made blocks / stashes, natural structures filtered out. |
| **SusChunk** | Finds **hidden bases**, not noise. In **Bases** mode (default) a chunk is only flagged with real base evidence buried under natural ground: several chests/barrels, shulkers, ender chests, crafting tables, furnaces, anvils, beds, enchanting, redstone (scored by how many *different* kinds), lit underground farms. Single chests (dungeons, shipwrecks, buried treasure) and anything in or next to a natural structure (villages, dungeons, mineshafts, strongholds, ancient cities, trial chambers, bastions, fortresses...) are ignored. **Activity** mode also shows tunnels, torches and portals on their own. Also: chunk age overlay. |
| **AmethystFinder** | Buds are grouped into whole geodes (across chunk borders). Generation gives ~25% fully grown clusters; buds only grow while a player keeps the chunk loaded. Only geodes where almost everything is fully grown (default 80%+) are highlighted, with the odds of that happening naturally (e.g. "1 in 2M"). Natural geodes are ignored. |
| **GrowthFinder** | Kelp tops generate at age 20–23; age 24–25 is only reachable by growing in a loaded chunk, which is hard proof of long loading. |
| **RotatedDeepslate** | Natural deepslate is always upright (axis Y). Sideways deepslate (axis X/Z) was placed by a player, typically patching a tunnel or a base entrance. Also flags cobbled deepslate (outside ancient cities). |
| **SpawnerFinder** | Spawners with a non-natural mob or no dungeon/mineshaft/fortress/stronghold/bastion around them were placed by a player. Shows the mob type. Also detects mob farms (big same-type mob clusters) and dropped-item piles. |
| **BaseRadar** | For zones full of bases: merges the evidence of every Hunt module (and StorageESP) into one target per location, ranks them (smart = evidence weighted by distance), shows beams only on the top few, a ranked HUD list and a mini radar. Mark targets as checked with **K** (or automatically after standing near one for 3 s) so you work through the area one base at a time; checked targets are saved per server. Quiet Mode replaces the per-module alert spam with one alert per strong new target. |
| **DonutHunter** | The DonutSMP hunting loop in one module. Turns on the right finders with Donut settings (spawners, storage, SusChunk in Bases mode, growth, player blocks, BaseRadar, PlayerDetector; restored when you turn it off). **Underground mode** (default, for mining): every chunk is scanned all the time and the HUD keeps a live list of the best leads with distance, direction and height ("#1 Player spawner (zombie) 18m E ↑5"), alerts on each new lead, marks leads checked when you visit them, and an **Explore** hint points to the direction with the most ground you haven't scanned yet. **RTP mode**: after every /rtp, /home or warp it waits until the area's chunks are loaded and scanned, then gives a verdict: **"Nothing here → /rtp again"** or **"2 leads · best 40m NE"** with a beam. Remembers checked areas and warns when you land on one again. It never types /rtp for you. |
| **TunnelFinder** | Highlights 1x1 shafts dug straight down, 1-wide 2-high tunnels and 1-wide staircases. Natural caves are never that straight and regular. |

![Hunt modules: tunnel, shaft, staircase, rotated deepslate, grown kelp, geode, spawner/farm tracers](docs/hunt.png)

> Krypton is closed-source, so ZERØ does not copy it; these modules implement the base-hunting techniques DonutSMP players use, all from data your client already receives.

![BaseRadar: ranked targets, mini radar, beams on the top targets](docs/base_radar.png)

![X-Ray (exposed only)](docs/xray.png)

### X-Ray and 2b2t's anti-xray

2b2t hides real ores that are fully enclosed in stone and sends **fake ores** in their place. The real positions never reach your client, so **no client-side X-Ray can see enclosed ores**. Anything claiming otherwise is either showing the fakes or asking the server (which gets you kicked).

What *does* work: blocks touching air, water or lava must be sent truthfully. With **Exposed Only** (on by default), X-Ray and BlockESP show only those, which means **real** ores in caves, ravines, lava lakes and tunnels, with all the fake noise filtered out.

X-Ray works with vanilla rendering, Fabric API's renderer (Indigo) and **Sodium** (tested with Sodium 0.8.14 for 1.21.11). The Sodium hooks are optional: they only load when Sodium is installed.

## Interface

### 2.4: update notice

When the game starts, ZERØ looks at this repository's latest release in the background. If there is a newer version, the title screen shows **"ZERØ x.y.z is available"** with what's new, and three buttons:

* **Go see**: opens the download page on GitHub in your browser.
* **Skip**: closes it now; it asks again next time you start Minecraft.
* **Don't show again**: hides **that version only**. The next version asks again.

**ZERØ never downloads or installs anything by itself.** You install the new jar yourself, and the first launch of a new version shows a **What's new** screen. Client → General: **Updates** (Ask / Off) and **Check for updates**. Each release also publishes the jar's SHA-256 in `version.json` if you want to verify your download.

| What's new | Update available |
|---|---|
| ![](docs/whats_new.png) | ![](docs/update_available.png) |

### 2.3: performance

Measured with every module on, in a real generated world (slow software-rendering test machine):

| | Before | After |
|---|---|---|
| ZERØ's cost per tick while chunks load | 15.6 ms | 4.9 ms |
| Cost per tick standing still | 9.9 ms | 1.9 ms |
| Cost per tick while travelling | 14.4 ms | 3.5 ms |
| Worst single stutter | 280 ms | ~28 ms |

* Chunk re-scans after block changes go through the scanner's time budget, at most once every 2.5 s per chunk, and only for changes that matter (not grass, water, leaves).
* SusChunk skips every 16×16×16 section with nothing to read (11 ms → 0.3 ms per chunk); TunnelFinder remembers block types, skips solid rock and the sky; SafeMiner's path search is capped at 0.7 ms per tick; SeedOreFinder spreads its checks over time.
* `ZERO_PERF=1 ./gradlew runClientGameTest` prints the cost of every module.

### 2.2: premium look + base confidence

* **Base confidence**: every place gets one number, "how likely is this a base", with the reasons: `89% Base ✔ Player spawner ✔ 5 storage blocks ✔ Buried: 3 kinds of base blocks`. Different kinds of clues combine (two medium clues beat one), the same clue repeated counts once, and it never claims 100%. Shown on BaseRadar's card (confidence ring), on beams, in the look label, in alerts and on DonutHunter's leads. BaseRadar alerts at 70% by default.
* **Smooth font**: the GUI, HUD and pop-ups use crisp vector text (Montserrat) drawn at your exact screen resolution instead of Minecraft's pixel font. Client → Look → Smooth Font to switch back.
* **Themes** (Client → Look → Theme): Zero, Midnight, Neon, Ember, Aurora, Gold, Mono, or Custom with your own two colors.
* A placed spawner no longer makes SusChunk / BaseFinder treat a base as a natural dungeon (dungeons are recognised by spawner + mossy cobblestone).

| Base confidence | Ember | Neon | Aurora |
|---|---|---|---|
| ![](docs/confidence.png) | ![](docs/theme_ember.png) | ![](docs/theme_neon.png) | ![](docs/theme_aurora.png) |

### 2.0: quieter, simpler, more accurate

* **Alerts** (Client panel → Alerts): **Everything** = a pop-up for every sign; **Important** (default) = bases, players and leads pop up, small signs of life (kelp, tunnels, geodes, deepslate...) merge into one rolling "Signs of life ×6" pop-up; **Minimal** = only bases, players and leads. At most 3 pop-ups on screen, sounds are spaced out (never a burst), module toggle pop-ups and chat lines are off by default.
* **Alerts history** (top bar `!`): everything ZERØ found, including what did not pop up, newest first, with an unread badge. Click a line to copy it.
* **Setup** (top bar `✦`): one click turns on exactly the right modules: DonutSMP hunt, 2b2t base hunt, Mining, Looting, Everything off.
* **Organised GUI**: categories Render / World / Hunt (all-in-one tools) / Signs (evidence finders) / Misc; panels pack themselves into tidy columns; each module's settings start with what it does, colors fold into a "Colors" group, and end with "Reset to defaults". The Client panel is grouped into General / Alerts / Look / HUD / Performance.
* **Hide All key** (Client → General): hides everything ZERØ draws until pressed again (modules keep running).
* **BaseFinder accuracy**: villages are recognised up to 3 chunks around their bell and other structures across chunk borders; 1 to 3 loose chests (shipwrecks, buried treasure, ruined portals, igloos) are ignored; a base needs varied evidence (a player-only block or 3+ kinds); evidence in neighbouring chunks counts, so a base cut by a chunk border is still found. Weak "possible" matches are off by default.

| ClickGUI | Setup | Alerts history |
|---|---|---|
| ![](docs/gui_v2.png) | ![](docs/setup.png) | ![](docs/alerts_screen.png) |


### Intro

The first time you open the GUI after joining a world or a server, ZERØ plays a 6-second motion-graphics intro: letters flying in with motion trails and glow, a light slash through the Ø, a shine sweep, "CLIENT" tracking in, cinematic frame, "Development made by PlumeTheCat & ClaudeAI", a loading sequence, then the screen splits open on the GUI. All text is rasterised from a vector font (Montserrat, OFL) at your real screen resolution, so it is sharp at any size. Click / any key skips to the reveal, Esc skips it all. Client panel → Intro: once per join (default), every time, or off.

[![ZERØ intro](docs/intro.png)](docs/intro.mp4)


| Profiles | HUD editor | Title screen |
|---|---|---|
| ![](docs/profiles.png) | ![](docs/hud_editor.png) | ![](docs/title_screen.png) |

| ClickGUI | Block picker | Saved finds |
|---|---|---|
| ![](docs/clickgui.png) | ![](docs/block_picker.png) | ![](docs/finds.png) |

* **Text boxes** support **Ctrl+V** paste (Cmd+V on Mac), Ctrl+C copy, Ctrl+X cut, Ctrl+A select all, Ctrl+Backspace delete word. Ctrl+V in the GUI pastes into search.
* **Profiles** (top bar): separate setups (modules, settings, keybinds, crosshair, HUD layout). Create blank / duplicate / rename / delete, and tick "Auto-load on this server" so each server loads its own profile when you join. Stored in `config/zero/profiles/`.
* **HUD editor** (top bar): drag every HUD panel (watermark, coords, module list, toasts, radars...) anywhere, with snapping to edges, centre and other panels. Right click = back to automatic position. Saved per profile.
* **Colors**: everything ZERØ draws can be recolored. **Block Colors** (Client panel, BlockESP or SeedOreFinder) opens a block color editor: pick a block (e.g. coal ore), then a color wheel, a swatch or a hex code (`#FF8A00` for orange). "Link ore + deepslate" colors both variants at once; right click a block to reset it. Every other module (StorageESP, SpawnerESP, BaseFinder, BaseRadar, SusChunk, Hunt modules, PlayerDetector, Freecam) has its own color settings. Colors are saved per profile.
![Block color editor](docs/block_colors.png)
* **Look Info**: aim at anything ZERØ highlights (even through walls) and a label next to the crosshair names it: "Deepslate Diamond Ore · predicted", "Large Chest", "Hopper", "Zombie Spawner", a player's name and health, X-Ray blocks... (Client panel → Look Info).
* **Right Shift** opens the GUI. Left click: toggle. Right click: settings. Middle click: bind. Start typing to search.
* **★ Finds**: every base, stash and sus chunk saved on the current server. You can copy coords and delete entries.
* **HUD**: watermark, module list, coords plus converted Nether/Overworld coords, nearby bases, player radar and toasts.
* **Performance options** (Client panel): Max Labels, Label Range, Detail Distance (far boxes skip outlines), Scan Budget (auto-halved below 30 FPS) and a Perf HUD showing ZERØ's own cost per frame.
* **Client panel**: accent colors and chroma, opacity, blur, HUD toggles, and "Hide Coords" streamer mode.

Everything is saved to `.minecraft/config/zero/` (`config.json`, plus `finds/<server>.json` and `finds/<server>.log`).

## Build it yourself

```
./gradlew build               # -> build/libs/zero-<version>.jar
./gradlew runClientGameTest   # headless in-game tests: features + seed-prediction accuracy
./gradlew runClientGameTest -PextraMods=/path/to/sodium.jar   # same tests with Sodium installed
```

Requires JDK 21. The screenshots above come from that automated test (small window, software rendering).

## Anticheat notes

* No module sends packets, or changes movement, rotation, interaction or inventory.
* Freecam keeps the real player as the camera entity, so vanilla keeps sending normal idle position updates.
* Chat messages and sounds from the client are local only.
* Fabric API itself tells the server it is a Fabric client, like any Fabric setup. ZERØ adds nothing to that.
