# Stellar Visuals

A Starsector mod that improves visual effects: weapons, engines, stars, explosions.

## Scope
- Cosmetic only. Never change damage, range, speed, AI, economy or any other gameplay value.
- Nothing of ours goes into save files, so the mod can be removed mid-campaign. In campaign code use transient scripts/listeners (`addTransientScript`) and `LunaCampaignRenderer.addTransientRenderer`, never persistent ones.
- If a saved value has to change for drawing, set it right before the layer that draws it and put it back right after, as `RingLight` does. Never leave it changed between frames.
- Never change an individual planet or star through `PlanetAPI.getSpec()`: the save stores every value that differs from the type default, including texture paths. Override the type in `planets.json` or draw on top instead. To give individual stars different looks, choose from a hash of the entity ID at draw time (see `StarLooks.seed`), not during map generation.
- Leave other mods' stars and planets alone: both types they add and vanilla types they restyle. `StarLooks` decides which stars we draw on. Exception: we may override anything from mods that only add or edit celestial bodies (Unknown Skies, Kaleidoscope), just never through `getSpec()`.
- Never replace or resize the game's asteroid pictures (`graphics/asteroids/*`, keys `terrain/asteroid_N` and `terrain/ring_asteroid_N`): in combat, hitbox, hit points and mass come from their pixel size. `CombatAsteroids` swaps the picture on asteroids that already exist. Never add, move or remove campaign asteroids either: they decide how many appear in a battle.
- Hidden caches pose as asteroids. Whatever changes the look of campaign asteroids has to change them too, and must never draw one the player hasn't detected (`CampaignAsteroidRenderer.hideDisguises`).
- The game looks straight down on everything. Draw flat things (discs, rings, shockwaves) face-on and circular, never tilted.

## Environment
- Game: 0.98.5a-RC10, Java 17. Paths below are relative to the game root, two levels above this folder.
- API source: `starsector-core/starfarer.api.zip` (read this before guessing at an API). Vanilla data and sprites: `starsector-core/data`, `starsector-core/graphics`.
- Never edit `starsector-core` or any other mod's folder.
- `java` on PATH is Java 8. Use the JDK in `jre/bin`, which `build.ps1` already does.

## Build
```
powershell -ExecutionPolicy Bypass -File build.ps1
```
Compiles `src/` to `jars/StellarVisuals.jar`. Close the game first. Data and shader changes need no build.

To see star shaders without starting the game (takes about 3 seconds, arguments explained in `tools/ShaderPreview.java`):
```
sh tools/preview.sh out.png corona:yellow:10 blackhole:blackhole:10:4.6
```
The same script draws the asteroids (`rocks:campaign`, `rocks:combat`, `rocks:measure`, all listed in the file).

`tools/make_star_surfaces.py` regenerates the star textures, `tools/make_icons.py` the map icons, `tools/make_asteroids.py` the asteroids (`--draft` and names for a quick try). A new asteroid picture also has to be added to `RockArt.Material`, `data/config/settings.json` and `data/lights/svfx_texture_data.csv`.

## Test
1. Enable Stellar Visuals in the launcher (needs LazyLib, MagicLib, GraphicsLib, LunaLib, Unknown Skies).
2. In `starsector.log` (expected in `starsector-core`), look for `Stellar Visuals <version> loaded`, then one line per star type with the texture and corona that won after all mods merged. `svfx_*.frag loaded` appears the first time each effect is drawn.
3. Check the effect on screen. Compiling is not proof that a visual works.

## Combat effects
- Drawn with our own `FxPool` and `FxBatch`, never with the engine's particles: those are capped and drop the oldest. `FxPool`, `FxBatch`, `FxTiles`, `ExplosionFx`, `WeaponFx`, `ShieldArcs` and `HullSpots` are shared with the preview tool and must not import game classes.
- Who shows what: ship deaths `DeathWatch`, blasts of torpedoes and mines `BlastWatch`, all other hits on ships `HitListener`, gun flashes `MuzzleWatch`, hits on asteroids `RockDebris`. Lights and shield ripples belong to GraphicsLib, shell trails to Trailer Moments.
- **Ship explosions:** `DeathWatch` hides the game's explosion by lowering the ship's explosion scale to 0.004, only between `notifyAboutToTakeHullDamage` and `reportDamageApplied` of the same hit. The first must always return `false`, `true` would save the ship. At 0 the sound would be gone too.
- Ships with a scale of 0.005 or less or a flash colour override have an explosion of their own from a script. Leave them alone.
- GraphicsLib's glow is suppressed for one frame per death. Longer would also remove its burning wrecks.
- All pieces of a wreck share ID, shield and picture of the whole ship. Use `getLocation()` and the collision radius for them.
- **Blasts** of torpedoes and mines (`BlastWatch`) are only read, because their spec also holds the damage. Fire and ring stay inside the damage radius and don't take over the torpedo's speed. Omega, Threat and Dweller weapons keep their own look.
- **Engine flames:** the API can't read the flame level, so `FlameState` repeats the game's rules. Never call `setFlameLevel`, `extendFlame`, `fadeToOtherColor` or `forceFlameout`: they change flight or can't be undone.
- `ShipFlames` hides the game's flames only between `BELOW_SHIPS_LAYER` and `BELOW_INDICATORS_LAYER`, because menus also call `ShipRenderListener`. It uses a ship's full transparency, or flames would give away a ship that fades out.
- Modded ships get our flames if their engine style only changes the colour (`ShipFlames.canDraw`). Leave the whole ship to the game if it has its own pictures, Omega drawing, a huge glow, an engine that points forward or sideways (scripts light those one by one) or one that a script swivels. The game itself never changes an engine slot after loading.
- `getSourceMod()` is null for a mod's skin of one of the game's ships. `ShipFlames.isFromMod` looks for its file. `getShipFilePath()` has backslashes on Windows, `loadText` refuses them.
- `MissileFlames` blanks colour and glow size of the engine slots from `BELOW_INDICATORS_LAYER` to `ABOVE_SHIPS_AND_MISSILES_LAYER`. The colour has to be transparent black: colour shifts make any other visible again.
- **Fleet trails:** the game's points and colours are part of the save. Only `Contrail.color` may change, and only within a frame. Multiply by view, sensor and contact alpha, or unidentified fleets show.
- `FleetTrails`, `ShipFlames` and `MissileFlames` use game classes outside the API (`campaign.fleet.*`, `loading.specs.EngineSlot`). Check them after a game update.
- **Weapons:** `HitListener.modifyDamageTaken` must always return `null`, anything else counts as changed damage. It knows the place, `reportDamageApplied` the result. Hits can be nested, so notes go on a pile and unclear ones are dropped.
- A beam's target is only valid while drawing (`BeamHits.look`). A new shot's age is only 0 in the `advance` of an every-frame plugin, not of a layered one.
- Glowing metal and dark spots belong to a ship (`HullSpots`) and move with it. Weapon pools never replace a visible particle, new hits make less instead. Explosion pools replace the oldest.
- Alien weapons are recognised by `BlastWatch.ALIEN`, shots without a weapon by the tags of their ship. Ships without debris or damage explosions (Dwellers) get no effect on the hull.
- `tools/make_effects.py` makes the pictures in `graphics/svfx/fx/`. Preview scenes: `boom:<hull>:strip:ours`, `blast:<projectile>:strip:ours`, `engines:<hull>:strip:ours` (with `rgb25-100-255-180` for the colour of a modded engine), `trails:straight:ours`, and `hit:`, `beamhit:`, `muzzle:`, `hitload:` for weapons (all listed in `ShaderPreview.java`), with `vanilla` for the game's version. Build first, the preview uses the classes in the jar.
- The log has one line per battle for each effect. `restored late` should be 0, `unclear` near 0.

## Data override rules
Files under `data/` merge with the vanilla file at the same path. Include only the fields being changed.
- JSON objects merge field by field; single values overwrite.
- JSON arrays **append**. Exceptions that replace: four-value arrays whose key contains `color` or `button`, and keys starting with `music_`. To replace any other array, make `"core_clearArray"` its first element. Example trap: `lightPosition` in `planets.json` has three values, so overriding it plainly appends.
- CSVs merge by ID column.
- To replace a whole file instead of merging, list it under `replace` in `mod_info.json`.

## Naming
- Prefix every ID we add (sprites, plugins, trails, CSV rows) with `svfx_`.
- Java lives in the `stellarvisuals` package.
- Sprites go in `graphics/svfx/` and are registered under `graphics` in `data/config/settings.json`. Combat plugins are registered under `plugins` in the same file.

## Libraries
Of the other installed mods, only these are relevant:
- **MagicLib** (source in its `src/`): `MagicTrailPlugin`, `MagicRender`, `MagicLensFlare`. Projectile trails need only `data/config/modFiles/magicTrail_data.csv`.
- **GraphicsLib** (mod ID `shaderLib`, docs in `jars/javadoc`, CSV columns in `data/lights/README.txt`): lights, ripples, shaders. For our own light CSVs, call `ShaderLib.init()`, then `LightData.readLightDataCSV(path)` in `onApplicationLoad`.
- **LazyLib**: math and vector helpers.
- **LunaLib** (mod ID `lunalib`, source in `src/`): campaign renderers (`LunaCampaignRenderingPlugin`; after a jump the game draws the system before their first call) and the in-game settings menu (`data/config/LunaSettings.csv`).
- **Unknown Skies** (mod ID `US`, source in `src/`): required, and we build on it. On a new game it gives many generated stars its own surface, clouds and halo, stored per star in the save. Never use one of its textures as a type default in our `planets.json`, or stars using that texture lose it from the save.
- **Trailer Moments**: a data-only trail mod, useful as an example. Trails merge by trail ID, not projectile, so adding one to a projectile it already covers will probably show both. Skip those projectiles or reuse its trail ID.

## Release
Leave `CLAUDE.md`, `build/`, `build.ps1` and `tools/` out of the zip. Before the first release, set `author` in `mod_info.json` and add a `.version` file, listed in `data/config/version/version_files.csv`, once there is a download URL.
