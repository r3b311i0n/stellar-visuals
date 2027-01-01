# Stellar Visuals

A Starsector mod that improves visual effects: stars, planets, space, weapons, engines.

## Scope
- Cosmetic only. Never change damage, range, speed, AI, economy or any other gameplay value.
- Nothing of ours goes into save files, so the mod can be removed mid-campaign. In campaign code use transient scripts/listeners (`addTransientScript`) and `LunaCampaignRenderer.addTransientRenderer`, never persistent ones.
- Known traces, all plain numbers that the game itself derives from `planets.json` or a drawing object, and all harmless without the mod (checked on 2026-12-25 with the game's own save code): `starCoronaColor` in the haze (`glowColor`) of planets close to a star when a campaign is generated, in running solar flares, in a fleet's tint near a star and in particles at a coronal hypershunt; the `iconColor` of black holes in the label of four academy missions; the cloud angle of giants. Never add one that is a path, key or class of ours.
- If a saved value has to change for drawing, set it right before the layer that draws it and put it back right after, as `RingLight` does. Never leave it changed between frames.
- Never change an individual planet or star through `PlanetAPI.getSpec()`: the save stores every value that differs from the type default, including texture paths. Override the type in `planets.json`, draw on top, or give only its drawing object a changed copy (see Gas and ice giants). To give individual stars different looks, choose from a hash of the entity ID at draw time (see `StarLooks.seed`), not during map generation.
- After every change to `StarPainter`, `GiantPainter`, `CityPainter`, `TidalRenderer` or `PlanetCopy`: build, then `python tools/check_saves.py` (3 seconds). It paints all planets of the newest save and compares what the game's own code would save, without starting the game.
- Leave other mods' stars and planets alone: both types they add and vanilla types they restyle. `StarLooks` decides which stars we draw on. Exception: we may override anything from mods that only add or edit celestial bodies (Unknown Skies, Kaleidoscope), just never through `getSpec()`. Colonies on planets of any mod get city lights, unless the mod gave the planet a light picture of its own.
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
Compiles `src/` to `jars/StellarVisuals.jar`. Close the game first. Console Commands is only needed for `CometCommand`, everything else builds without it. Data and shader changes need no build.

To see star shaders without starting the game (takes about 3 seconds, arguments explained in `tools/ShaderPreview.java`):
```
sh tools/preview.sh out.png corona:yellow:10 blackhole:blackhole:10:4.6
```
The same script draws the asteroids (`rocks:campaign`, `rocks:combat`, `rocks:measure`) and rings (`rings:bands:ours`, `rings:dust2@3000:ours:0.5`, `rings:disc:ours:0.4`, or `vanilla`), all listed in the file. Giants: `giant:cream:h1`, `giant:gas_giant` for the old look. City lights: `city:jangala:ours`. Shadows on rings and moons: `shade:` with a family from `python tools/check_shadows.py scenes`. Magnetic fields: `field:air:5:ours:storm:aurora`. Solar flares: `flare:yellow:5:ours`. Star surfaces: `sun:yellow:5:ours`. Black holes with their sky: `hole:purple:5:ours`. Neutron stars with their beams: `pulsar:200:5:ours`. Jumps: `jump:transverse:5:ours:1.5`. Aka Mainyu and Eventide on their way around the star: `orbit:duzahk1:strip:ours`.

`tools/readme_media.sh` makes the pictures and clips of `README.md` (`docs/images`). Run it with the names of those an effect appears in after changing its look (`bash tools/readme_media.sh storms`). In the scenes `sun`, `flare`, `storm` and `jump`, `vanilla` still has our star or our clouds, for fair comparisons of one effect. Use `game` (also `game:blackhole:5:4.6`) for the game without anything of ours.

`tools/make_star_surfaces.py` regenerates the star textures, `tools/make_icons.py` the map icons, `tools/make_asteroids.py` the asteroids, `tools/make_giants.py` the giants (`--draft` and names for a quick try), `tools/make_heat.py` the heat of Aka Mainyu (after changing giants). A new asteroid picture also has to be added to `RockArt.Material`, `data/config/settings.json` and `data/lights/svfx_texture_data.csv`.

## Test
1. Enable Stellar Visuals in the launcher (needs LazyLib, MagicLib, GraphicsLib, LunaLib, Unknown Skies).
2. In `starsector.log` (expected in `starsector-core`), look for `Stellar Visuals <version> loaded`, then one line per star type with the texture and corona that won after all mods merged. `svfx_*.frag loaded` appears the first time each effect is drawn.
3. Check the effect on screen. Compiling is not proof that a visual works.

## Black holes bend the sky
`StarRenderer.bendSky` asks which holes, `LensBatch` and `svfx_lens.frag` draw. `ScreenCopy` holds the copy of the screen, for jumps too. `LensBatch` and `ScreenCopy` are shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-29: **only the sky** bends, never dust, clouds, planets or fleets, or they would appear beside their real place. Of three drafts "B, clear": what lies right behind the hole becomes a ring (`RING`) at 2.8 radii, just outside the bright part of the disc. At 2.0 the disc hid it, at 3.8 it competed with the disc.
- So it has to happen on `TERRAIN_1`, while only the sky is on the screen. The clouds of nebulas come on `TERRAIN_2`, and they show where fleets are slowed and hidden.
- Only black holes with our disc (`hasDisc`), and not their small copies in hyperspace, where clouds cover most of the sky.
- The picture of the sky and its three layers of points don't get larger with the zoom, the hole does. The picture stands still on the screen, the points move with 1, 1/2 and 1/4 of the fleet's speed.
- Beyond the edge of the screen the copy is mirrored, smaller versions of it (mipmaps) keep stars from flickering where the sky is pressed together. The bending ends at 12 radii (`EXTENT`), nothing changes beyond that.
- Thin bright circles at `RING` are right: a star exactly behind the hole looks like that.
- **The sky inside the ring is dimmed to 0.45 (`INSIDE`)**, look approved by the user on 2026-12-29. All of the sky is pressed together there. At full brightness, and brighter still at the ring as in the draft, its points streaming over the disc flickered far more in flight than an unbent sky (purple 37 instead of 20%, Gargantua 96 instead of 54%, normal speed, zoom 2). Blurring helped less and wiped out the stars.
- After every change: `python tools/check_holes.py` (3 seconds: which holes, how far, settings, errors), then in flight, both looks at the same time (40 seconds): `python tools/check_flash.py hole:purple:straight:flies40@1.5:past200:sky-US_background142 hole:purple:ours:flies40@1.5:past200:sky-US_background142`, the same with `gargantua` and `sky-US_background118n`. `ours` has to stay below `straight`: now 31 against 43% and 32 against 38%. One of the twelve scenes measured was higher (Gargantua, `sky-US_background158`, `flies20@1.5:past0`, zoom 2: 42 against 36%).
- The disc itself is above the limit of 25% when a fleet flies past, the game without us is at 0%. That is older than the bending. The user knows the numbers and keeps the disc as it is (2026-12-29). The option `follow` keeps the hole in the middle and hides that, so never judge flicker with it alone.
- Preview: `hole:purple:5:ours:sky-US_background142`, with `straight` for our disc before a sky that isn't bent, `game` for the game without us, `gargantua`, `two`, `at-480,300`, `film5:ours:flies20@2.5:past250`. `LENS=file` tries another shader. Try dark and colourful skies.
- Cost on the test computer at 1440x1440: 0.14 to 0.18 ms for each hole in view.

## Gas between close stars
`GasStream` decides between which stars gas flows, along which curve, and draws it with `svfx_stream.frag`. `StarRenderer` tells it about the stars and only reads from them. `GasStream` is shared with the preview tool and must not import game classes.
- The user's condition (2026-12-30): **nothing hardcoded, it has to work with generated stars.** Everything comes from kind, size and place, never from names or IDs of systems. The ID only gives the seed.
- The denser star receives (black hole, neutron star, white star, then the smaller one), the largest other one gives. Each does so once at most. Ties never go by the present position, or the gas would change its mind while they move. Only up to a gap of 2400 units, and only between stars that we draw on (`StarLooks.pick`, black holes only with our disc).
- Chosen by the user on 2026-12-30: a narrow stream with torn shreds and a hot spot where it arrives, of three drafts (the others were a wide veil and a spiral). **The giver decides how torn it is** (`wind`): blue giants and supergiants lose wide, clumpy gas as in Cygnus X-1.
- **Half as thick as in the last draft** (`THICKNESS`). The user found that one too thick at Aether zoomed out. Judge the width at the game's farthest zoom (0.33), not close up. Seen in the game and called good on 2026-12-30.
- Neutron stars and white stars that receive gas get a small, faint disc. On normal stars the gas lands with a glow on their surface, drawn over the star on `TERRAIN_3`, all else behind it.
- Around white and normal stars the gas has to fade soon after it arrives (`left` in the shader), or a thin, clean arc is left.
- Stars go around each other clockwise (a positive orbit time in the game), our discs of black holes turn counter-clockwise. So the disc of a hole that receives gas is mirrored (`isMirrored`), but only while there is gas.
- It does no harm, so it has to stay fainter than stars and flares. In most close pairs coronas fill the gap anyway.
- After every change, at the same time (50 seconds): `python tools/check_streams.py` (rules and curves for 5000 made up systems and the newest save, prints its pairs as scenes), `python tools/check_holes.py` (settings, errors, mirrored disc) and `python tools/check_flash.py gas:blue_giant-1188+black_hole-170@3170:ours gas:yellow-878+neutron-220@2069:ours` (at 0% of 25%).
- Preview: `gas:blue_giant-1188+black_hole-170@3170:5:ours` (type, radius and place of each star), with `before` for our mod without gas, `game` for the game's, `gap` or `receiver` for a closer view, `gargantua`, `zones` for where fleets are harmed, `black`. `STREAM=file` tries another shader.
- Cost on the test computer at 1440x1440: 0.2 ms for a whole pair, up to 0.9 ms close up.

## Comets
`Comet` holds the orbit, the shape of the tails and the drawing (`svfx_comet.frag`), `CometRenderer` decides which system has one, `CometCommand` is the console command. `Comet` is shared with the preview tool and must not import game classes.
- **Off by default** (the user, 2026-12-30, after seeing them in the game: "They look weird but I can't think of a way to make them look good right now"). Don't switch them on or name them as a feature before the user likes a new look.
- Chosen by the user on 2026-12-30 of three drafts: "mostly dust". A dull, curved tail of dust and only a hint of blue gas. The others had equally strong tails, or small rocks in the dust.
- **It has to look like a part of the background**, because nobody can interact with it (the user, after a bright first draft). So it is painted on with normal blending like asteroid belts, never added as light, in dull colours, and no brighter than a belt. The test stops above 175 of 255 at the brightest point, the head.
- Drawn on `TERRAIN_1`, right after the sky. The clouds of nebulas come on the next layer and show where fleets are hidden, so nothing may cover them.
- **Nothing is saved.** Place and tails follow from the star's ID and the game's clock alone. The orbit must never depend on where planets are today (`far` adds up the radii of their orbits), or comets would change.
- The setting Comet Chance goes from 0 (the default, also `USUAL` in `CometRenderer`) to 100. 6.7 means that at any moment about 1 in 15 systems shows one, which is what the user wanted when they were on. A usual orbit shows its tails for about a sixth of the time. If a comet around every star isn't enough for the chance, orbits get shorter. `SUITABLE` is the measured share of systems that can have one: only normal stars we draw on, no brown dwarfs, several stars only if they are close together, no abyssal or hidden systems.
- The closest point stays 1.3 times as far out as the corona harms fleets (`ROOM`), or it would look like a danger zone.
- Dust is followed grain by grain, fine dust flies straight away from the star, coarse dust lags behind. Close to the head all of it lies on one line as thin as a hair. Spreading it there folds the mesh and shows a hard edge, so it fades in over 100 units (`THIN`), and the shader draws a soft neck instead.
- `soft` in the shader: cut off at a limit, dense gas becomes a flat, solid band.
- **Console Commands must stay optional** (the user): no dependency, and nothing of ours may use `CometCommand`. Without that mod the build leaves the class out and warns. Never release such a jar, `make_release.py` checks it.
- `svfx_comet` works around any star, also with a chance of 0, and never puts the comet into a corona. `svfx_comet off` takes it away.
- After every change: `python tools/check_comets.py` (10 seconds, also after a game update), then `python tools/check_flash.py comet:yellow-827/US_jungle-140@3507,-3174:ours:head:look0,60` (12 seconds, at 0% of 25%).
- Preview: `comet:yellow-827/US_jungle-140@3507,-3174:0:ours:day-6:0.33:look900,2700:belt3700` (star, planets and their places), with `head` to follow the comet, `day20` for days after the closest point, `belt3700` for an asteroid belt beside it, `before` for our mod without a comet. `python tools/check_comets.py scenes 6` prints systems of the newest save. `COMET=file` tries another shader.
- Cost on the test computer at 1440x1440: 0.2 ms at the farthest zoom, 0.5 ms close up.

## Black holes without the animated disc
`planets.json` weakens the game's purple halo and edge band, or they would drown our disc. `HoleGlow` draws the missing part wherever the disc isn't drawn: in star systems with the setting off, without shaders or if a shader failed, and always for the small copies that mark gravity wells in hyperspace (`JumpPoint.render`). There a Gargantua is gold while it is gold in its system, everything else purple. Change its two weak colours together with `planets.json`.
- The well's alpha comes from `getAlphaMultFromAbyssalDepth()` and the sensor fader. Leave neither out, or undiscovered black holes show.
- Codex, tooltips and intel show the hole with our weaker edge band. We can't draw there.

## Rings of dust and ice
`tools/make_rings.py` makes the two sheets in `graphics/svfx/rings/`. It uses the finished rocks of `make_asteroids.py`, so run it again after changing those. The sheets replace `rings_dust0` and `rings_ice0` by key, so rings of other mods change too. `rings_special0` stays the game's.
- Keep the layout: 1024 px wide, four bands of 256 px, inner side on the left. Mods also use odd band numbers and widths, which wrap around.
- Every band keeps the brightness, opacity and layout across that players know (`LIGHT`, `OPACITY`, the script checks it). The same band is often drawn 2 to 4 times on top of itself.
- About 40% of all uses are the spiral discs around black holes. Slanted or long clouds look like rope or wool there, so look at `rings:disc:ours:whole:0.33` (the game's farthest zoom) with TILE=2000 after every change.
- `RingLight` uses classes outside the API: `GLListManager` to make the game forget the old tint of spiral rings, `RingBand` and `CombatViewport` to draw rings a second time for their shadows. Check them after a game update.
- Nothing may stand out along the ring, the picture repeats every 1024 units. The script stops if a clump does.

## Shadows of planets and moons
`Shadow` holds the rule and the drawing (`svfx_shadow.vert`, `svfx_shadow.frag`), `ShadowRenderer` finds who can shade whom. `Shadow` is shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-30: planets on their own rings and asteroid belts, and moons that go dark behind their planet. Moons on giants only as the true sliver at the edge (about 7 units), no round spot. **No shadows on belts around stars**, offered and not chosen.
- **70% of the light goes away** (`Shadow.DARK`, also the default in `LunaSettings.csv`, change both. The setting Shadow Strength is that share itself). Chosen by the user in the game on 2026-12-31. On stills they had called 85% too dark and 57% good, on films 85% the best. So only the game itself decides here.
- The edges follow from the star's real size on the map (user, 2026-12-31). Crisper and softer ones were turned down.
- **The star lies in the plane of the map here.** With the raised light that the game shades planets with, shadows would end at 1.67 radii and miss nearly all rings. Black holes count with the bright part of their disc (`DISC`).
- A planet that goes around a star and all that goes around it are a family. Shadows only fall within one, up to 3 stars and 8 bodies. Several stars cast one shadow each, as strong as their share of the light. No shadows where light comes from everywhere (nebulas). Fleets and stations stay lit.
- Up to four bands of a ring overlap, so black over each would make soft edges too dark. Instead: put the sky back, draw the rings in black, blend the lit rings back where there is light. For that `keepSky` has to run after everything else of ours on `TERRAIN_3`, so `ShadowRenderer.Before` is a renderer of its own and the last one in `StellarVisualsPlugin`. The worlds themselves have to come before the auroras.
- **Never paint black over the air of a planet.** It is see-through, so a black circle showed around moons before a nebula (seen by the user on 2026-12-31, fix called good in the game the same day). It fades into a copy of the screen from before the planets instead (`keepGround`, the end of `TERRAIN_2`, where the clouds of nebulas are there already). Previews before the nearly black sky hide such faults: always look with `bright` too.
- The game draws the clouds of a nebula a second time over everything, at a fifth of their opacity (`TERRAIN_8`). So worlds inside one, dark ones too, have a veil of cloud in front. That is right.
- Rings are drawn again by the game's own `RingBand.render`, only through `RingLight.drawAgain`, or belts around Gargantuas keep a cold tint. Belts of the star that cross the rings of a planet are drawn again in their own light (`Shadow.next`).
- Asteroids get their light from `ShadowRenderer.lightLeft`. **Only the place may decide there**, or hidden caches stand out from the asteroids around them.
- The shader takes only sunlight away from worlds, the night side and city lights stay.
- No shadows at all, moons included, while our asteroids aren't drawn (`CampaignAsteroidRenderer.isOn`, or after an error in them): the game's own would stay lit in the shadow (user, 2026-12-31).
- Known limit: a moon with an Orbital Fusion Lamp gets dark too.
- The formula stands in `Shadow.hidden` and in the shader, change both together.
- After every change: `python tools/check_shadows.py` (5 seconds, also after a game update), then `python tools/check_flash.py` with a `shade:` scene (at 0%).
- Preview: `shade:orange-650@-6825,-1556/gas_giant-350@0,0/barren-60@616,67,16/rings=ice3@850+dust2@975:0:ours:0.33` (stars, planet, moons with days for one orbit, rings), with `before` for our mod without shadows, `game` for the game's, `look500,100`, `dark0.6`, `bright` for a colourful sky. `SHADOW=file` tries another shader.
- Cost on the test computer at 1440x1440: 0.17 ms for the rings of a planet at the farthest zoom, 0.34 ms close up, 0.05 ms for a moon.

## Gas and ice giants
`planets.json` gives the five types new pictures (codex, missions, and everything if the rest fails). `GiantLooks` chooses a look per giant from its ID, `GiantPainter` puts it on, `GiantFlow` lets the clouds drift. `GiantFlow` is shared with the preview tool and must not import game classes.
- `CampaignPlanet.getGraphics()` is never saved, `getSpec()` is. `PlanetCopy.give` therefore calls `planet.getSpec()` first, clones it, lets the painter change the clone and gives it to the drawing object. `takeBack` undoes that. All three painters go through it, never call `setSpec` anywhere else. Never change `getGraphics().getSpec()` itself, it can be the object of the whole type.
- The game replaces the copy when a planet changes (`applySpecChanges`), so `GiantPainter` compares it every frame, and in all systems every 60 frames: Abyss systems only appear during a game.
- In `planets.json` only change `texture` and `glowTexture` of these types. The generator saves values it works out from the others, and other mods' buildings save the cloud picture. Our clouds are only on the copies. `sortString` in `mod_info.json` loads us after Unknown Skies, or its types keep its pictures.
- Generated giants have `:planet_` in their ID. Their tint must not decide the picture, other mods change it during a game. All others were made by hand and keep the colour they had before us. Gas giants among them get thick clouds (`svfx_giant_clouds1.png` to `3`) in their old cloud colour over the surface `amber`. The list `BEFORE` holds the old colours.
- Hand-made gas giants need loose banks of cloud and a surface that changes its colour from band to band. Closed bands over a plain surface look far too uniform (rejected by the user on 2026-12-25). `BANKS` in `GiantLooks` says which of the three cloud pictures each one gets and which are upside down, so that similar colours never share a pattern.
- `make_giants.py` reads the average colours from `GiantLooks.java` and stops if a picture differs. Picture and `_wind.png` belong together, or storms get torn apart.
- `GiantFlow` draws into the picture the game holds, so it moves on every planet that uses it, and has to be put back (`end`). The thick clouds of hand-made giants are a second moving picture, the haze stands still. About 0.2 ms per picture, 30 times a second, only for giants in view. 11 MB for each moving picture.
- `CampaignPlanet`, `Planet` and `PlanetSpec` are outside the API. Check them after a game update.

## Tidally locked worlds
`TidalRenderer` lets Aka Mainyu (`duzahk1`) always turn the same side to its star and slows down the clouds of Eventide. `TidalLock` holds angles and speeds, is shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-30: **follow the game's texts.** Aka Mainyu is "tidally locked", seen from the side (from the pole was turned down), with winds of 5 degrees a second. That is 2600 km/h on a world as large as Jupiter, its text says "thousands". Eventide has one day per year, which the game already does (`setRotation(0)`), so it must not be locked. Its clouds move 4 degrees a second instead of 9 (1 looked like a still picture).
- The spin and cloud angles are saved. So all angles are only changed between `TERRAIN_2` and `TERRAIN_3`, while the game draws the planets, and always put back first, whatever went wrong. No copy of the values as in `PlanetCopy`, so it doesn't matter which painter dresses the planet.
- **The hot side faces the star.** The game lets the night side of Aka Mainyu glow red and draws a red rim there, which the user saw as "sides reversed" once it was locked (2026-12-30). While it is locked, `GiantPainter` gives its copy the picture `svfx_giant_heat.jpg` (`tools/make_heat.py`) as glow, with `useReverseLightForGlow` off: then the game adds it without any light, so the picture alone says where it is hot. That only works because the star always stands above the same place of the picture (`SUN`), so change it together with `TidalLock.facing`. The game draws the night rim in the glow's colour, so `HEAT_COLOR` has to be cold. Over the old blue ground the heat turned pink (`HOT_GROUND`). About as much red as the game's glow; brighter looked like a lava world. The game's script says "Hot Jupiter, stark blue", so the user chose blue between the heat and the night side. That blue is part of the same picture.
- **The heat shows only while the planet is turned** (`TidalLock.glow`, called by `TidalRenderer` together with the angles). Lists, tooltips, the colony screen and battles draw the planet from the same copy, but spinning, so the hot side would turn into the dark there. Without OpenGL 3.3 or `ARB_texture_swizzle` there is no heat at all (`CloudSheets.heatReady`).
- The lock has to follow the height of the light too, not only its direction, or the day side wanders by 33 degrees.
- Left alone if type, spin or cloud speed differ from the game's scripts: then another mod has changed the world. Aka Mainyu also if its picture comes from another mod, because without our heat the game's red glow would stay on the wrong side. Only Kaleidoscope's picture gets replaced by ours (`GiantLooks.isOurs`). Until 2027-01-01 such a planet was locked without the heat.
- Only on the map of the system. Colony screen, lists and battles show the planet as the game turns it.
- `check_saves.py` lets both go around their star once, also with an error in the middle, and measures that the heat is on the day side.
- Preview: `orbit:duzahk1:strip:ours`, with `before` for our mod with the setting off, `game` for the game without us.

## City lights
`CityPainter` lights up the colonies of one system: the current one, or the closest one within 3000 units while in hyperspace, so that all is ready on arrival. `CityPlan` decides where towns and roads are, `CityLooks` kind and colours, `CityLights` paints. `CityWatch` reads how the colonies are doing, `CitySlots` holds the pictures that carry the lights.
- The game's own layer for night lights carries them (`glowTexture` with reversed light: additive, drawn twice, times the star's light). Copies of the values as with the giants (`PlanetCopy`): compare every frame, because a planetary shield resets them many times a month. Gas and ice giants get no lights, so the two painters never meet.
- `graphics/svfx/cities/` holds 16 black pictures of 2x2 px as slots, one per colony. We paint them while the game runs (10.7 MB for planets of radius 90 and more, 2.7 MB below or if a system has more than 6 colonies) and shrink them again when the player leaves. Planets get the game's values back before a slot is emptied or used again.
- Planning (up to 0.2 s) and painting run on a thread of our own, which must not touch the game or OpenGL. Reading the surface and handing over the picture happen while drawing. Only the first frame after loading waits.
- **Secrets:** only colonies that are not hidden, not condition-only and have a survey level above `NONE`. Never light up or darken anything because of ruins or `decivilized`: living colonies have those too, and elsewhere the player has to find them. A fallen world is one we saw alive, or one with lights and `$wasCivilized`.
- Some getters change saved data: use `getMemoryWithoutUpdate()`, ask `getPopulation()` only of the player's colonies, never call `getSuppressedConditions()` or `Misc.getMaxMarketSize()`. Never keep a `MarketAPI`, saving replaces those of empty planets.
- `$recentlyBombarded` has no end of its own, the days are on the entries it requires (`getRequired`).
- The order of towns must never depend on the size of the colony, or cities move when it grows. The same goes for the seed: planet ID, nothing else.
- Water is only looked for on worlds with `habitable` or `water_surface`, or blue ice would count as sea. Without land, cities float.
- What the user chose: the 21 worlds with lights keep their colour (`KNOWN`), Sindria also the places of its cities (traced from the game's picture). Nachiketa and Raesvelg have a new aurora, Mairaath, Eldfell and Qaras lost their faint haze, any other haze stays below the lights. Lava and unknown light pictures are left alone.
- **Moving auroras** (Nachiketa, Raesvelg): `Aurora` works out how the curtains move, once, as a table. `AuroraFlow` draws lights and aurora into the slot with `svfx_aurora.frag`, 30 times a second and only in view (0.1 ms, 5 MB more each). Without shaders `CityLights.aurora` paints a still one with the same formula, so change both together. The cities themselves never move or flicker. A slot's `AuroraFlow` has to end before the slot is emptied (`CitySlots.empty` does both).
- `CityPlan`, `CityLooks`, `CityLights`, `Aurora` and `AuroraFlow` are shared with the preview tool and must not import game classes.
- Light of the star: ask the planet (`getLightColor`), not its light source. They differ around double stars and distant companions, and it is null in other systems right after loading.
- Known limit: an Orbital Fusion Lamp also brings out the towns below it by day. The game lights surface and glow with the same second light.
- The game puts night lights at the wrong place in battles. A `lightPosition` 1000 times as long in the copy cures that.
- The colony screen lights planets from the front, so lights hardly show there. In systems whose light comes from a nebula they never show on the map. Both as without us.
- Preview: `city:jangala:ours:turn180:h0.2`, with `vanilla` for today's lights, `size3` to `size8`, `alive0.5`, `damage0.5`, `t12` for a moving aurora after 12 seconds. The worlds are in `tools/worlds.tsv`.

## Magnetic fields and their auroras
`FieldRenderer` draws the fields of planets and stars, `FieldRing` holds the rules and the mesh, `svfx_field.frag` the look. `PolarRenderer` and `PolarLight` draw auroras at the poles of planets that have a field and air. `PlanetAxis` is the only one of them that uses game classes outside the API (`CampaignPlanet`, `Planet`, `BaseLocation`), check it after a game update. `FieldRing`, `PolarLight` and `Aurora` are shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-30, after the look of 0.12.0 had been "kinda meh": on planets fine, broken lines in the wind of the star, pressed together on its side and drawn out behind the planet. Around stars loose ropes of gas. Turned down: anything clean or uniform (one perfect dipole, evenly filled), wide bands of gas, calm fields brighter than in 0.12.0.
- Calm fields have at most 1.5 times the game's light, ropes 1.25 times. Fields that are bright already (the teal one of Unknown Skies) keep the game's brightness (`FieldRing.boost`, `even` in the shader). Each field hints at the colours of its own storms. The light ends where it ended before, and nothing marks the real limit of the hiding zone.
- **A storm shows by movement**, not by an area that gets brighter (the user's idea). Lines and ropes are thrown about in the storm's colours, with a faint glow between them, so that the hiding place can be seen.
- **Ropes hold on to the inner side** and are only ever thrown outwards, the inner one an eighth as much as the outermost. At the height of a storm the two outer ones tear (`breaks`). The torn-off piece has exactly the strands that the rope lacks (`frayed` draws both), is flung out, rolls up like a plasmoid and goes out shred by shred. The user asked for all of that.
- The storm of a planet runs from outside down to the poles (`burst`), then the aurora gets brighter, most on that side (`PolarLight`).
- Moving fleets push lines and ropes aside (`FieldRenderer.wakes`). The light comes from `FleetShips.seen` and their present speed, and nothing is remembered: a trail would show where a fleet went into hiding.
- **A storm hides fleets.** So its light has to fill the arc of the game's active flare, never go beyond it, and stay clearly brighter than the calm field. That is why the setting brings the game's look back below 0.3 instead of getting fainter. Storms run most of the time, and most of them are only 10 to 20 degrees wide: look at those too. The lines end at different angles inside the arc (`late` in the shader), straight ends look cut out. It also has to reach as far out as the game's (`stormy`), fleets are hidden there too.
- **Hiding the game's strip** (`StripRenderer`, also for coronas): each field has a sprite object of its own, never saved. A width of 1e9 makes the strip show only the transparent edge of its picture. Set in `TERRAIN_1`, put back in `TERRAIN_7A`, and always put back first, whatever went wrong. The field must never be invisible.
- Only the class `MagneticFieldTerrainPlugin` itself is ours. Other mods' subclasses keep the game's look.
- The poles follow the planet's own tilt, pitch and rotation, taken from the drawing object because `GiantPainter` turns some giants upside down. They sit 3 to 12 degrees beside the axis, 40 to 60 on ice giants (`FieldRing.axes`, `GiantLooks.isIce`, which includes `US_gas_giant`). Field and aurora have to use the same poles.
- **The game's own aurora** (Balar, Skoll, Chaxiraxi): `GiantPainter` gives them our copy of the picture (`svfx_giant_aurora.png`, 2x2 px, filled by `CloudSheets.copyAurora`). `PolarRenderer` makes it transparent only while the planets are drawn and ours comes on top. So the game's aurora shows in battles, lists and whenever ours is off. Never swap the values of a planet every frame: the game would build its globe anew each time.
- `glPushAttrib(GL_TEXTURE_BIT)` also saves the settings of the texture that is bound at that moment, and `glPopAttrib` undoes what was changed on it in between.
- GLSL: `mod(n, n)` is `n` instead of 0 on many graphics cards for some whole numbers. Round before using it to close a pattern, or it shows a cut.
- Skoll's and Balar's magnetic poles pass almost straight through the line of sight once per turn. Nothing seen from above may depend on the direction of the pole on the screen, or it flickers then.
- Three worlds have a haze although a condition says `no_atmosphere`. They lose the aurora from survey level `PRELIMINARY` on, where the game shows that condition. Earlier, it would give the condition away.
- The noise comes from a picture of random numbers (`FieldRing.grain`), several times faster than working it out. The shader blends the four corners itself: the graphics card does that in 256 steps only, which shows as dots on the strands.
- Noise stands still for a moment at every whole number of time. If all places reach those together, a storm stops and starts every 3 seconds. So each place has a beat of its own (`beat`), or time goes around in a circle (`drift`).
- Displacing the lines more strongly or finely folds space, and lines close into small rings. The wind only changes heights above the ground, or the small poles get out into the tail.
- Strands have to fade out before they get finer than the pixels (`room`). Look at storms enlarged, on the rock world and the gas giant too: small pictures hid dots, hatching and a faint circle.
- Cost on the test computer at 1920x1080, when they fill the screen: 0.8 ms for a field, up to 1.7 ms while ropes tear, up to 0.25 ms for an aurora.
- After every change: `python tools/check_fields.py` compares light, visible edge, narrow storms, hidden strip, seams and the end of the loop with the game's own class (30 seconds). Then `python tools/check_flash.py field:star:ours:storm0-30-1:palette0 field:barad:ours:storm120-70-1` (25 seconds, at 2% of 25%).
- Preview: `field:air:5:ours:storm`, `field:star:11.1:ours:storm0-30-1` (a rope has just torn, the next moments show the piece), `field:barad:5:ours:0.45`, `field:mazalot:5:ours:1.4:aurora`, `fleet` for a passing fleet, `film14:...:life7` for a whole storm. `FIELD=file` tries another shader.

## Surfaces of stars
`StarPainter` gives stars of the same type different pictures and angles, `StarSurface` and `svfx_surface.frag` let the surface boil. `StarSurface` is shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-26: all 11 new pictures, and convection as realistic as possible by kind of star. Yellow and orange stars and red dwarfs are lively, red giants have a few huge, slow cells with strong contrast, brown dwarfs have slow banks of cloud. A first draft with a third less contrast and half the speed looked like a still picture to the user.
- `StarPainter` works like `GiantPainter`: a changed copy through `PlanetCopy`, compared every frame. Only stars with our own picture of their type, about a quarter of all: Unknown Skies has given most others one of their own. Twins in a system never get the same picture if there is another. The choice comes from the star's ID.
- `make_star_surfaces.py` stops if a picture's average colour is off from its type. That average also comes back from the save test unchanged, because nothing of ours is saved.
- The shader only multiplies what the game has drawn (`GL_DST_COLOR, GL_SRC_COLOR`, 0.5 changes nothing), so it works on every picture, those of Unknown Skies too. It turns with the star: tilt and pitch come from the drawing object (`PlanetAxis.lean`).
- `tint` is the average colour of the star's picture, not its corona colour. The shader tells kinds of stars apart by it, and the corona colour took Unknown Skies' stars for the wrong kind.
- The averages in the last lines of `cells()` belong to exactly that formula. Change only `contrast` for more or less effect, or measure them again, all over the star and not at one place.
- `cells()` looks at 8 corners of a wide grid instead of 27 places, which made it 2.5 times faster. Its random numbers come from whole numbers (`shuffled`, up to 700), the only ones that are the same on every graphics card, or cuts show between cells. The factors for length and beginning of a life belong together: with others nearly all cells were in step now and then, and the star pulsed.
- All stars boil, those of Unknown Skies too (chosen by the user on 2026-12-27, look approved on a film). White and blue ones only shimmered before, so faintly that the user asked whether it works on Magec. Now they have small cells, blue ones about three quarters and white ones about half as strong as yellow ones, giants too.
- Three pictures of Unknown Skies are nearly white all over (`Orange_2`, `White_2`, `Blue_2`) and can only get darker. Grey looks like stains there, so their lanes are golden or pale blue (`bright` in the shader). `Orange_2` has so much blue that only blue compared with red shows it isn't a white star.
- The game itself gives Duzahk's star a glow. `StarLooks.isDuzahk` keeps that from counting as the work of another mod.
- Stars nod by 8 degrees at most (`NOD`). From 10 on their pole shows, where the game's coarse sphere tears the picture.
- Multiplying can't add colour. Where a dark cell crosses a pale patch of a red star, the patch turns sand-coloured close up. No full cure was found.
- Fine detail fades out before it gets smaller than a pixel, or stars flicker while they turn.
- Preview: `sun:yellow:8:ours`, with `vanilla` for the still picture, `picture-svfx_star_red_giant_2.jpg`, `us-Yellow_2` for one of Unknown Skies, `tilt20`, films with `film12`. `SURFACE=file` tries another shader, `STARS=folder` other pictures.
- Cost on the test computer at 1920x1080: 0.2 ms for a yellow star at the farthest zoom, up to 1.8 ms if one fills the whole screen, about the same for white and blue ones, 0.5 ms for brown ones.

## Neutron stars
`svfx_neutron.frag` draws a tight glow with a shimmer around our crust (`svfx_star_neutron.jpg`), as glare. `svfx_haze.frag` draws a smooth haze farther out, through `FlareRenderer`.
- Chosen by the user on 2026-12-29: **no rays on all sides**, real neutron stars have none, the magnetic field lets gas escape only at the poles. A smooth haze (`0.10`, a version a quarter brighter was turned down) and a thin bright edge instead of a thick white ring. Three finished drafts with field lines, trapped gas or a spiral wind, hot spots and streams into the game's beams were turned down.
- **The game draws faint rays of its own**, from 50 to 300 units above the surface: a `StarCoronaTerrainPlugin` that marks where fleets are harmed. The haze takes their place, so it has to reach exactly as far, gets weaker as evenly as the harm does, and must never be fainter on average. The same class hides the rays and draws the haze, so they come back together if anything fails. Neutron stars with flares (other mods) keep the game's look.
- The setting is that of solar flares, below 0.3 the rays come back.
- Most of the white ring is the game's own edge band, so `atmosphereColor` in `planets.json` makes that weaker. At 50 instead of 110 the star looks cut out.
- Every neutron star the game makes is a pulsar. Its two beams belong to the game and are a danger zone: never change their look or speed (one turn takes 3 to 6 minutes).
- Known limit: the haze has no gap behind a planet, where the corona does no harm.
- Light compared with the game's: 2.7 times up to 1.5 radii, 1.2 times up to 2.5, the star itself 76%.
- Judge them with `pulsar:200:5:ours` beside `pulsar:200:5:game`, which has the corona and beams of the game's own classes. `neutron:neutron` and `game:neutron` leave them out, which misled the user once.
- After every change: `python tools/check_haze.py` (3 seconds, also after a game update), then `python tools/check_flash.py pulsar:200:ours` (at 0%).

## Ion storms
`FlareRenderer` draws them with `svfx_ion.frag` and the mesh of `FlareRing` (`drawStorm`). They are the game's `StarCoronaAkaMainyuTerrainPlugin`, a corona of a planet.
- Not only Aka Mainyu has one: the game's generator gives one to every gas giant that is the first planet of its star and close enough to it (300 to 500 units, Yav at Dalar's Star in the test save), and so do scripts of DME, UAF and Seeker, also on a lava world and a moon. So size, colour (the planet's `atmosphereColor`) and direction always come from the game.
- Chosen by the user on 2026-12-30: "whorls" (of veils, whorls and strands of the magnetic field), because the text of Aka Mainyu says "complex whorled magnetotail". The game's strip floated 50 units above the planet, with hard corners.
- **It harms fleets only within 50 degrees of the direction to the star**, most at the surface and evenly less until the end. The light follows that and has to rise from the planet itself.
- **The faint tail behind the planet does no harm** (`svfx_tail.frag`, `FlareRing.drawTail`). Chosen by the user on 2026-12-30 from a veil, whorls and fainter whorls (this one), because a real magnetotail points away from the star. It must stay far weaker than the storm, or players take it for a danger zone: on average 26% of the storm's light beside the planet, 9% behind it. The test allows up to a quarter.
- The tail is three times as long as the storm (`TAIL`), so it can be on the screen when the planet isn't (`stormRadius`). Without its shader there is only the storm.
- Whorls get smaller with storms below 300 units and planets below 230 (`size` in the shader), or they are too coarse on moons (`orbit:yod2b:3:ours:1`). Larger ones keep the size the user has seen.
- 1.7 times the light of the game's strip in all (Aka Mainyu 1.77, Yav 1.65, measured on 2026-12-30): new light in the first 50 units, which the game leaves dark, twice as much in the third after that, the same farther out.
- The game's strip stays with a setting of solar flares below 0.3, without shaders, without a star, for storms with flares and for other mods' subclasses.
- Speeds in the shader have to be multiples of 0.025.
- After every change: `python tools/check_haze.py` (3 seconds), then `python tools/check_flash.py orbit:duzahk1:ours:nomark orbit:yav:ours:nomark orbit:yod2b:ours:nomark` (a minute, at 0%). Preview: `orbit:duzahk1:33:ours`, `orbit:yav:33:ours:0.33`, with `game` for the game's, `notail` for the storm alone, `seed3` for another storm. `ION=file` and `TAIL=file` try other shaders.
- Cost on the test computer at 1080x1080: 0.15 to 0.18 ms for the storm, 0.15 to 0.26 ms more for the tail.

## Solar flares and coronas
`FlareRenderer` draws the wide, faint corona and the flares of normal stars, `FlareRing` holds the rules and the mesh, `svfx_flare.frag` the look. `StripRenderer` hides the game's strips and counts the time, for magnetic fields too. The bright corona close to the star and the prominences are still `StarRenderer`. `FlareRing` is shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-26 as the most realistic of two finished drafts: "Eruption", torn, curling clouds of gas. Earlier drafts looked like slices of cake (straight sides, a clean arc at the end), brushes or combed hair, look for those after every change, on small flares and white stars too.
- **Flares must not follow the danger zone** (the user, 2026-12-27, after two films with an edge along a circle). No rule that light has to stay inside it, fill it, or be as bright as the game's: the game's own flares swing past the end of the zone and stop short of it, too. Every strand of gas (`ends`) and every ray (`paces`) has a length of its own, up to 1.4 times that of the flare (`LONGER`, the same in `FlareRing`), and gets fainter all along the way. The largest length is a circle again: nothing may still be bright there.
- **A flare damages fleets in its whole arc from its first moment on**, however weak it still looks, but its gas needs up to 40 s to reach the end. The user found that delay misleading (2026-12-26). So rays grow out from the star and get brighter during the first tenth of the rise (`lit` in the shader, 3 to 10 s, small flares 2 to 4 s) and stay until the gas has come. Full brightness within a second looked like a lamp that is switched on, so the user chose the slow start (2026-12-27). They fade softly from the star outwards. With an end like that of the gas they looked like torn flags, with one common end like a fan, and with lengths that differ much from ray to ray like a broom. The harm itself stays the game's.
- The harm is strongest at the star and falls to nothing at the far end. It doesn't depend on the flare's strength.
- Large flares damage farther out than the game shows them (Asphodel: seen until 3700 units, damage until 4600). The user wants the length they always had, so `FlareRing.shown` repeats the game's cut. `containsPoint` uses the shadows of planets only if `isAnythingShortened()`.
- A flare never stays at its full strength. It rises (10 to 20 s for small ones, 30 to 100 s for large ones) and falls just as long. The shader gets both as `age`, 0 to 1 to 2.
- Its life, as the user asked for a better animation: fire at the edge of the star, gas climbs behind a torn front (`climb`), streams in surges, tears off at the star (`tail`), drifts away, grows, dissolves and gets redder. The way the gas is thrown (`thrown`) depends on `age`, so it fits flares of any duration. Only brightening and dimming a finished cloud looked dead. The light ebbs from the turning point on without a halt: large flares once kept nearly half of it until the last moments and then seemed to be switched off.
- Gas that moves fast makes fine detail flicker. Small flares at zoom 2 on blue stars had more than three flashes a second on 63% of the worst window (WCAG 2.3.1 allows 25%). Slower gas hardly helped, long strands instead of flakes did (`small` in the shader): now at most 5% for small flares and 21% for large yellow ones at normal speed. While the campaign is sped up, the gas keeps its normal speed (`StripRenderer.advance` counts one step per frame, for fields too) and only the life of the flare gets faster, or it would be up to 41%. That way it is at most 23%, both at zoom 2. Measure again after making gas faster, finer or brighter: `python tools/check_flicker.py` (40 seconds, the worst flares found so far).
- Large flares on white stars get more light from the haze and less from the gas, or they are plain white (`pale`).
- Flares only for exactly `StarCoronaTerrainPlugin` on stars with our normal look (`StarLooks.isNormal`). Black holes and other mods' stars keep the game's strip, neutron stars get a haze (see Neutron stars).
- Preview: `flare:yellow:5:ours`, with `vanilla` for the game's, `small`, `largest`, `s0.3:falling`, and films of a whole life: `flare:yellow:film10x4:ours:life20`. Stills hide the worst faults, judge flares in motion.
- The animation begins again after 11560 s, twice `StarShader.TIME_PERIOD`. Whatever multiplies `p.y`, `a.y` or `flow` in the shader has to be a multiple of 0.5, or flares jump then. Speeds that are multiples of 0.05 are not enough: 0.15 only loops over the double period.
- The side of a planet's shadow runs almost along the rays, so it has to fade across them, over 3 degrees (`SOFT` in `FlareRing`).
- Working out the eight corners of `noise` together has a third fewer instructions, but is not faster on the test computer. Don't try it again.
- Cost on the test computer at 1920x1080: 0.4 ms for a calm corona, about 0.8 ms with a flare at the farthest zoom, up to 4 ms if a large one fills the whole screen close up. `flare()` stops early where no light can be, or the longer strands would cost a third more. The card changes its speed, so compare versions in turns with `MEASURE=400`.
- After every change: `python tools/check_flares.py` looks for ends along a circle, flares that are too faint, light behind planets and a jump at the end of the loop (2 minutes for all stars, `FLARE=file` for a draft). Then look at whole flares with the dark tones lifted, and film them from far enough away that the picture doesn't cut off the ends.

## Clouds of nebulas and hyperspace
`tools/make_clouds.py` makes the five sheets in `graphics/svfx/clouds/` (about a minute, one sheet by name 5 to 25 s). They replace the `terrain` keys `nebula`, `nebula_blue`, `nebula_amber`, `deep_hyperspace` and `deep_hyperspace_glow`. The small `_map` pictures stay the game's.
- 4x4 clouds per sheet, each with an empty border. Outline, opacity, brightness and colour of every cloud stay the game's, because they show where fleets are slowed and hidden. The script stops if one is off.
- About six clouds overlap everywhere, so fine detail belongs into colour, opacity stays soft. In battle clouds are never turned: no common direction, no mark that is recognised again. The corners of hyperspace clouds wobble: no long straight lines.
- The violet one (`nebula`) is also the cloud of every battle outside a nebula. The storm flash (`_glow`) is made from the hyperspace clouds, the name `hyperspace` makes both.
- The game paints white glints into the hyperspace clouds. They look like stars, but sway with the gas. Ours are blurred to a faint glow (`SOFT`, chosen by the user on 2026-12-25, although vanilla has the points). The script stops if points come back.
- The game makes mipmaps only up to 1024 px, so `CloudSheets` adds them to the pictures it has loaded, while the game starts (`addMipmaps`, the giants too). Loading them a second time cost about 1 s. That is only left for cards without OpenGL 3.0, and must never happen later: sprites in use would keep the deleted picture.
- `svfx_clouds` in `settings.json` keeps the game's blue and amber pictures loaded for missions of other mods that name them directly.
- Compare with the game after every change, in all three colours, because blue and amber are thinner than violet and the same folds look different there: `clouds:amber:ours:1:ships`, `clouds:nebula:ours:battle:0.5:ships`, `clouds:hyper:ours:storm` (with `vanilla` for the game's version, all listed in `ShaderPreview.java`). `CLOUDS=folder` shows drafts.

## Lightning in hyperspace storms
`StormRenderer` draws it, `StormWatch` reads the game's storms once per frame, `StormBolts` holds the rules, `BoltShape` one bolt, `BoltBatch` the drawing. The last three are shared with the preview tool and must not import game classes.
- Only read. Storm cells, their flicker, fleets and memory are saved and decide about strikes: never call `newBurst`, `setWait`, `setNumBursts`, `stop` or `advance` on a flicker, or `addScript`.
- **Never show where an unseen fleet is.** A moving fleet makes its storm cell flash without a break. So a flash only gets a bolt if we saw its waiting time run out (`StormBolts.cell`), and lines to fleets need the sensor and contact faders in every frame (`FleetShips.seen`).
- A flash is recognised by `flicker.getAngle()`, a stroke by a new `HyperStormBoost` on the fleet, damage by a rising `$stormStrikeTimeout`. Old `HyperStormBoost` scripts are in saves, so the first look at a fleet only takes notes.
- At most one new line per fleet and second. A fleet that has just lost its line may take damage without one, but a push must never look like damage.
- The cloud on `TERRAIN_7` hides nine tenths of what is below it, so the line is drawn on 6B and again on 7A. The light in the cloud multiplies what is there (`GL_DST_COLOR, GL_ONE`) and is weaker close up: strong flashes have to stay below a quarter of any 341x256 pixels (WCAG 2.3.1), measure that after making anything brighter.
- Ships on the map are drawn at 0.07 (capital) to 0.11 (frigate) of their size. `FleetShips` uses a game class outside the API for their place, check it after a game update.
- Preview: `storm:cloud:strip:ours`, `storm:strike:0.06:ours:2`, `storm:push:...`, with `vanilla` for the game's flash alone.

## Jumps
`JumpRenderer` draws them, `JumpWatch` reads the fleets, `JumpFx` holds the rules and what happens when, `JumpBatch` and `svfx_jump.frag` draw. `JumpScreen` shows the player's own way through instead of the game's static. `JumpFx` and `JumpBatch` are shared with the preview tool and must not import game classes.
- Chosen by the user on 2026-12-27 from three drafts, "bent space" for all three parts: in open space a round wormhole as in Interstellar, each ship shrinks into its middle with a small ripple, and the player's view flies through. The others were torn space with bolts and streaks of light. Only the jump itself: jump points, gravity wells and gates at rest stay the game's.
- At jump points and gates the game's opening stays, ours only lets space around it tremble. Bending there pushed the game's ring outwards like a second opening.
- **Only read.** All jumps run through one script of the game (`CampaignEngine$2`). It waits until ships have stopped shaking, so never call `setJitter`, `endJitter` or `setExtraAlphaMult`.
- **Never show where an unseen fleet is:** nothing for `isHidden()`, light times both sensor faders. `FleetShips.seen` holds that rule for jumps, storms and fleet trails.
- `isInJumpTransitionWarpOutStage()` stays true until the end, so it can't tell leaving from arriving. A jump within one system shows by the fleet's leap (`LEAP`), because sped up there may be no frame without ships.
- A transverse jump stays wound up for only 0.01 s. If no frame falls into that time (40% of cases at 60 frames a second), the game lets the level sink to 0 for a second and jumps only then. So the opening keeps the highest level (`wound`), or it closes and opens again, as the user saw on 2026-12-27.
- Ships are moved on copies of the screen, without and with the fleets: taken away with the first, put back smaller from the second. Whatever is the same in both isn't part of the ship. Stars that shine through between the shaking copies must not be moved or brightened. Ripples need another copy after that, or gone ships come back.
- Openings are drawn in two passes, first the space around all of them, then insides and rims. In one pass an opening wipes out the rim of one beside it, and copying the screen in between cuts them open.
- The layers matter: openings on `TERRAIN_SLIPSTREAM`, the copy without ships at the start of `FLEETS`, ships on `TERRAIN_8`.
- **The sky behind an opening** is the texture of the game's default background, which the game fills with the sky of the system it draws. Before the player arrives, it is still that of the last system. So the way into a system shows only haze and lines until then (`swaps` in the shader). An opening in hyperspace shows the last system visited, also if it leads to another.
- `Passage` follows the game's fading of the map, so it fits while paused or sped up. LunaLib's layers aren't drawn while the map is black, so `JumpScreen` is a transient UI listener. It silences the static only in frames in which ours is drawn. Without shaders the static stays.
- Light compared with the game's: 98 to 100% at jump points and gates, more than before in open space. The way through is much darker than the static (0.012 instead of 0.10 on average in its first half second), as the user wanted it soft.
- After every change: `python tools/check_jumps.py` (3 seconds, also after a game update) lets the game's own script move pretended fleets. Then `python tools/check_flash.py jump:transverse:ours:huge:from4 jump:arrive:ours:huge jump:screen:ours:huge:inward:from1.5` (45 seconds, at 9% of 25%, the game's own arrival is at 14%).
- Preview: `jump:transverse:strip:ours:1.5`, `point`, `gate`, `arrive`, `screen`, with `large`, `nebula`, `inward` (into a system), `five` fleets at once, `film6:...:from4`, and `vanilla` for the game's version.
- Cost on the test computer at 1920x1080: 0.1 ms for an opening, 0.3 to 0.7 ms with its ships, 1.7 ms for five large fleets, 0.5 ms for the way through.

## Combat effects
- Drawn with our own `FxPool` and `FxBatch`, never with the engine's particles: those are capped and drop the oldest. `FxPool`, `FxBatch`, `FxTiles`, `WeaponFx`, `ShieldArcs`, `HullSpots`, `HurtPlaces`, `HurtFx`, `GunSmoke`, `BeamGlow`, `ShieldSkin` and `ShieldBatch` are shared with the preview tool and must not import game classes.
- Who shows what: hits on ships `HitListener`, gun flashes `MuzzleWatch`, light where beams begin `BeamWatch`, hits on asteroids `RockDebris`, shields `ShieldRenderer`, smoke on damaged ships and knocked out guns `ShipSmoke`. Lights and shield ripples belong to GraphicsLib, shell trails to Trailer Moments.
- **All explosions belong to the game and GraphicsLib**: dying ships and fighters, wrecks that break, blasts of torpedoes and mines, missiles and decoy flares that are shot down. The user had ours removed on 2027-01-01, after turning down one look after the other. Leave them alone and build new ones only if the user asks. The old code is in commit 7796e3e (0.26.0).
- All pieces of a wreck share ID, shield and picture of the whole ship. Use `getLocation()` and the collision radius for them.
- **Engine flames:** the API can't read the flame level, so `FlameState` repeats the game's rules. Never call `setFlameLevel`, `extendFlame`, `fadeToOtherColor` or `forceFlameout`: they change flight or can't be undone.
- The API only gives the full tint of a flame (`getCurrForBase`). The game mixes it in by how far the system is switched on, so `FlameTint` does that too, or flames keep a system's colour up to 3 s too long. Tints that other scripts add stay at full strength.
- Hidden engines light up only if the system also changes the size or glow of flames.
- `ShipFlames` hides the game's flames only between `BELOW_SHIPS_LAYER` and `BELOW_INDICATORS_LAYER`, because menus also call `ShipRenderListener`. It uses a ship's full transparency, or flames would give away a ship that fades out.
- Modded ships get our flames if their engine style only changes the colour (`ShipFlames.canDraw`). Leave the whole ship to the game if it has its own pictures, Omega drawing, a huge glow, an engine that points forward or sideways (scripts light those one by one) or one that a script swivels. The game itself never changes an engine slot after loading.
- `getSourceMod()` is null for a mod's skin of one of the game's ships. `ModHulls` looks for its file. `getShipFilePath()` has backslashes on Windows, `loadText` refuses them.
- `MissileFlames` blanks colour and glow size of the engine slots from `BELOW_INDICATORS_LAYER` to `ABOVE_SHIPS_AND_MISSILES_LAYER`. The colour has to be transparent black: colour shifts make any other visible again.
- **Fleet trails:** the game's points and colours are part of the save. Only `Contrail.color` may change, and only within a frame. Multiply by view, sensor and contact alpha (`FleetShips.seen`), or unidentified fleets show.
- `FleetTrails`, `ShipFlames` and `MissileFlames` use game classes outside the API (`campaign.fleet.*`, `loading.specs.EngineSlot`). Check them after a game update.
- **Weapons:** `HitListener.modifyDamageTaken` must always return `null`, anything else counts as changed damage. It knows the place, `reportDamageApplied` the result. Hits can be nested, so notes go on a pile and unclear ones are dropped.
- **The game's hit glow** hid our hits, so `HitGlow` makes it smaller, only for shots: 0.75 of its size (the user, 2026-12-27, it was 0.55 before). The size sits in the spec, and it stays changed after the battle: go through `HitGlow.resize`, which knows the original, and never multiply twice. 0 means a size from the shape, different for each shot class. **Every gun fires its own copy of the shot spec** (`gun.getProjectileSpec()`), `getAllProjectileSpecs()` only holds the originals. Tests with stand-ins don't notice that, use the game's own spec classes.
- **Beams keep the game's full glow at the target** (the user, 2026-12-27). It was shrunk to 0.55 like that of shots, although only gun hits had been compared, and a third of the light at the impact was gone: our sparks and glowing metal add detail, not light.
- **Whenever an effect of the game is hidden or made smaller, measure how much light is left** beside the game's version, for each kind of thing it applies to, and tell the user. For hits of guns: `python tools/check_light.py 0.55 0.75 1` (20 seconds, sizes of the old glow). With 0.75, hits on armour and hull keep about half of the game's light (at the brightest point 75 to 89%). With 0.55 it was a quarter. Its numbers for "shield" only hold for ships that keep the game's shield, those for "our shield" for all others.
- **Light at the muzzle of beams** (`BeamWatch`, `BeamGlow`), chosen by the user on 2026-12-27 from three drafts, "hot lens": scattered light, and a white-hot point that flares up at full charge and cools down after the shot. Never sparks or smoke. Sized by the beam (largest from width 40 on), also for the warheads of Gorgon, Gazer, Hydra and Dragonfire, always weaker than the light at the target.
- One light per weapon and barrel, never per beam object: every burst makes new ones. `weapon.getBeams()` and `getFirePoint(i)` count barrels in the same order. The light along the beam only exists together with the beam, or it hangs in space as a smudge.
- Not for lamps and dishes (`isDecorative`), beams below 5 damage per second or 7 wide (they aim: the Dragonfire's is 6 wide, the Paladin's real beams 8), aliens, dark cores, and modded beams with a script of their own, many of which draw such a light already.
- After every change: `python tools/check_beams.py` (3 seconds, also after a game update), then `python tools/check_flash.py beam:guardian:ours:target beam:many:ours` (at 9% of 25% with `STRENGTH=1.5`, the same as without our light. Not while building, the check uses the jar). Preview: `beam:hil:strip:ours:target`, `before` instead of `ours` for no light at the muzzle, `beam:many:0.7:ours`. In `.wpn` files, remove `#` comments before reading numbers.
- Cost on the test computer: 0.12 ms per frame for 60 beams at once, with waiting for the card.
- **Torpedoes and bombs:** the missile itself deals the damage of a direct hit, then its blast skips that ship. So `HitListener` shows wound or shield light (`WeaponFx.wound`, `shield`), the blast itself is the game's. Ships that only the blast reaches get neither. The blast's glare hides the first second. Simple bombs have a blast without a picture (`isShowGraphic()` is false if `particleCount` is 0) and are treated like shells.
- A wound's size and direction come from the outline at the hit (`Hull.room`, `Hull.wayOut`), not from the collision radius, or slim ships glow beside the hull. The game often puts missile hits exactly on a corner of the outline, so test those too.
- A beam's target is only valid while drawing (`BeamHits.look`). A new shot's age is only 0 in the `advance` of an every-frame plugin, not of a layered one.
- Glowing metal and dark spots belong to a ship (`HullSpots`) and move with it, also with a whole wreck. When it breaks (`isPiece()`), they fly on and fade within 0.8 s. Weapon pools never replace a visible particle, new hits make less instead.
- Alien weapons are recognised by `Aliens.isAlien` (tags in `TAGS`), shots without a weapon by the tags of their ship. Ships without debris or damage explosions (Dwellers) get no effect on the hull.
- `tools/make_effects.py` makes the pictures in `graphics/svfx/fx/`. Preview scenes: `engines:<hull>:strip:ours` (with `rgb25-100-255-180` for the colour of a modded engine), `trails:straight:ours`, and `hit:`, `beamhit:`, `beam:`, `muzzle:`, `hitload:` for weapons, `hurt:` for damaged ships (all listed in `ShaderPreview.java`), with `vanilla` for the game's version. Build first, the preview uses the classes in the jar.
- The log has one line per fight for each effect, `restored late` should be 0, `unclear` near 0, and most ships below half hull should have smoked. Effects hand their line to `BattleLog.add` and never write it themselves: `isCombatOver()` stays false in simulations and after "Claim Victory", so `BattleLog` keeps the text and writes it when the campaign, the title screen or the next fight appears.
- Modules of a moving ship have speed 0 in the game. Take speed and turning from the parent ship (`Hull.spot`).

## Smoke on damaged ships
`ShipSmoke` is the plugin, `SmokeRenderer` finds the ships, `HurtPlaces` chooses the cells, `HurtFx` holds the look.
- Chosen by the user on 2026-12-26 from three drafts: grey smoke from half hull and a warm glow in the holes, **no flames and no embers**. The game has no flames on living ships either.
- Only read from ships. `getArmorGrid().getGrid()` is the live armour: changing it changes the fight.
- Most cells of the armour grid lie beside the hull and lose armour too, so each cell is tested against the outline. `getLocation(x, y)` is a corner of the cell, not its middle.
- Smoke lies above ships and shields (`CONTRAILS_LAYER`, below fighters, missiles, shots and marks), so it has to stay thin: together at most 0.45 opaque. Measure that after making anything denser, standing ships are the worst case.
- Space is nearly black, dark smoke is invisible there. It turns mid-grey as it drifts off. Large ships are slow, so it has to be pushed off over the nearest edge or it just covers the ship.
- Fog of war doesn't hide ships in a battle, transparency, phasing and two flags do (`Hull.isHidden`). A ship that fades out must not be given away.
- Knocked out guns smoke far more than the hull. New places keep away from them if another one is open, but a gun must never silence a ship: under fire some gun is nearly always out. Places used to wait near one, and frigates then hardly ever smoked (0.13.0).
- Never on fighters, wrecks, aliens and the bodies of stations (their modules smoke).
- Ships outside the view smoke too. The view can move and zoom while the game is paused, and ships that come into it then would have no smoke.
- Cost on the test computer: 0.1 ms per frame for one ship, up to 0.4 ms for 15 to 30 badly damaged capital ships.
- Judge it in motion: `sh tools/film.sh out.mp4 hurt:eagle:film6:vanilla:moves hurt:eagle:film6:ours:moves` (needs ffmpeg, about 12 s). `MEASURE=300` with a `hurt:` scene prints the time per frame. `hitload:4:ours:hurt` shows a large battle with damaged ships.

## Smoke at knocked out guns
`GunSmokeRenderer` finds the guns and takes the place of GraphicsLib's `WeaponDamageSmoke`, `GunSmoke` holds the look.
- Chosen by the user on 2026-12-26 from three drafts, "soot and glow", then made 50% thicker: a blackened gun with small dark red cracks, and smoke that starts narrow and dense at the gun and gets wide and light. GraphicsLib's hid the gun and much of the ship, and marked nothing on a moving one.
- **It tells the player which gun is out.** That is what the soot is for. Cracks must not look like holes in the hull (wide, orange) or like lamps (round, bright), both were tried.
- `replaceOld` removes GraphicsLib's plugin from the battle, which makes a new one each time. Only after our renderer was added, and `giveUp` puts it back. If the player turned weapon smoke off in GraphicsLib, there is none of ours either.
- `isDisabled()` is also true for guns that scripts of alien weapons switch off without damage (`isForceDisabled`) and for guns that are out for good. Neither smokes. The scripts also do that to guns that are knocked out already, those stay marked until they are repaired (`isStillOut`).
- Not on fighters (one gun's smoke is larger than they are) and Dwellers. On Omega and Threat ships it does, because GraphicsLib's did.
- Preview: `hurt:eagle:6:ours:weapon`, `weapons` for three guns, `allweapons`, `back3` for guns that work again after 3 seconds, with `vanilla` for GraphicsLib's. At its densest spot (the 50th densest pixel) a small or medium gun hides about 0.85 of what is behind it, a large one 0.91, GraphicsLib's 0.94. Don't make it denser. Measure it with `only:white`, `only:black` and `hull0.9` (no smoke from the hull), on the Eagle and the Onslaught.
- Cost on the test computer: 0.2 ms per frame for 22 guns, 0.6 ms for 330. Finding the way off the hull takes up to 0.2 ms per gun, so only 4 new ones per look.

## Shields
`CombatShields` is the plugin, `ShieldRenderer` hides the game's shields and draws ours, `ShieldHits` tells it about hits, `ShieldSkin` holds the state of one shield, `ShieldBatch` and `svfx_shield.frag` draw it. `ShieldPicture` finds out whose picture a shield has.
- Chosen by the user on 2026-12-27: **nothing large inside the bubble**, everything happens at the edge. Plasma strands, a thin film, hexagons and a mere refinement of the game's were all turned down. The body is as plain as the game's.
- **The outline moves like the game's**, as far and as fast (`alive`). The user likes that far more than a perfect circle. How far and how fast follows the game's rule for the size of the shield, only the shape is less regular.
- High flux (from 70%, `CALM`) shows as loops of light at the edge, a quarter shorter than in the first draft. **The higher the flux, the calmer the outline**, because loops and a moving outline together were too distracting.
- Hits: the edge gives way a little, a wave runs to both sides, warmth stays for 5 s as in the game. Beams only warm. Opening: light at both ends. Overload: the edge breaks into pieces, all gone after half a second. A normal switch-off fades as in the game.
- **The arc the player sees is where the ship is protected.** Our light has to end where the game's does, also while the shield opens.
- **Light of hits on our shields:** the glow of `WeaponFx` is weaker there (`OTHER_GLOW`), because our shields light up at hits themselves. It is 0.7 (the user, 2026-12-27, it was 0.4 before). Compared with the game, middle of ten guns on Eagle, Wolf and Onslaught: 106, 91 and 106% where the shot lands, 97, 80 and 81% at the strongest moment, but only 63, 63 and 42% of all light within 2 s, because it fades sooner. The Vulcan is the extreme, 177 to 185% where it lands. The same value holds for beams. Measure it with `python tools/check_light.py 0.75 wolf` (20 seconds, any ship, the part "our shield"). For pictures: `shield:eagle:0.1:ours:hit-hellbore` beside `vanilla`.
- The game draws a shield right after its ship. Ours come at the start of the next layer, on `CONTRAILS_LAYER` for ships with modules, whose own shield the game draws above them.
- Hide shields with `setDoNotRenderShield`, never with `setSkipRendering`, which our hits obey. If it is set already, a script wants no shield. It is always put back before anything else on `BELOW_INDICATORS_LAYER`.
- Aliens and shields with a mod's own picture keep their look (Knights of Ludd, VIC, Diable, RAT, Tahlan). Mods change pictures during a fight, so `ShieldPicture` looks in every frame (38 ns). The names of pictures are not reliable, texture IDs are. If it fails, only the game's own ships get new shields.
- `ShieldPicture` reads fields of `combat.systems.G`. After a game update run `python tools/check_shields.py`, it names the class to look for.
- Known limits: ships that shake with coloured copies (some systems) don't shake their shield, and a mod that replaces the game's picture file itself isn't noticed.
- After every change: `python tools/check_shields.py` (50 seconds) tests hiding and putting back with pretended ships, then light, ends of the arc and flicker. Then look at `shield:eagle:film5:ours:struck`, `opens`, `rises` and `overloads` beside `vanilla`, and at a frigate and the Paragon, whose shield closes all around.
- Cost on the test computer: 0.1 to 0.2 ms for a shield that fills the screen, 0.5 to 0.9 ms for 30.

## Shared code
Look here before writing a helper. LazyLib, MagicLib and the game's `Misc` come first, but not in classes that the preview tool shares.
- **An error must never end the game or leave something hidden.** Every effect catches `RuntimeException | LinkageError` wherever the game calls it, puts back what it has hidden or changed, writes one line into the log and then stays off (`broken`, `giveUp`). Whoever hides something has to give up together with whoever draws ours: `WeaponEffects` tells `HitListener`, which gives the hit glow its size back.
- `ModSettings` reads the player's settings. A missing switch counts as on, a missing number as 1 if nothing else is given (`HitGlow.USUAL`).
- `ShaderFiles` compiles shaders. `LazyShader` keeps one together with the object that draws with it, in a static field.
- `Hull` answers what effects ask about a ship in battle: how visible it is (`alpha`, `isHidden`), whether it is made of metal, its outline, how a place on it moves, which guns are out. It only reads.
- `Aliens.isAlien`, `FleetShips.seen`, `PlanetCopy`, `StripRenderer` and `BattleLog` hold rules that several effects have to follow in the same way. Don't repeat them.
- Drawing order and sizes that the preview needs too are in the shared classes (`draw` in `HurtFx` and `GunSmoke`, `WeaponFx.drawSmoke`, `drawLight` and `usualGlow`, `JumpFx.radius`), so that game and preview can't differ.
- The preview tool reads some numbers from the text of the sources: the `_EXTENT` values in `StarRenderer`, `CombatAsteroids.HITBOX`, `CampaignAsteroidRenderer.VISIBLE_RADIUS`, constants of `RockShader` and the materials in `RockArt`. If one is renamed, the tool stops with an error.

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
"Vanilla" or "the game" means the game with all required mods, Unknown Skies included. Show what they draw in every comparison and count it as today's look.

Of the other installed mods, only these are relevant:
- **MagicLib** (source in its `src/`): `MagicTrailPlugin`, `MagicRender`, `MagicLensFlare`. Projectile trails need only `data/config/modFiles/magicTrail_data.csv`.
- **GraphicsLib** (mod ID `shaderLib`, docs in `jars/javadoc`, CSV columns in `data/lights/README.txt`): lights, ripples, shaders. For our own light CSVs, call `ShaderLib.init()`, then `LightData.readLightDataCSV(path)` in `onApplicationLoad`.
- **LazyLib**: math and vector helpers.
- **LunaLib** (mod ID `lunalib`, source in `src/`): campaign renderers (`LunaCampaignRenderingPlugin`; after a jump the game draws the system before their first call) and the in-game settings menu (`data/config/LunaSettings.csv`). Never write a percent sign there: LunaLib formats the texts, and "70% flux" ended the game when the menu opened (2026-12-27).
- **Unknown Skies** (mod ID `US`, source in `src/`): required, and we build on it. On a new game it gives many generated stars its own surface, clouds and halo, stored per star in the save. Never use one of its textures as a type default in our `planets.json`, or stars using that texture lose it from the save.
- **Trailer Moments**: a data-only trail mod, useful as an example. Trails merge by trail ID, not projectile, so adding one to a projectile it already covers will probably show both. Skip those projectiles or reuse its trail ID.

## Release
Code is under MPL 2.0 (`LICENSE`), pictures under CC BY-NC-SA 4.0 (`LICENSE-ART.txt`), chosen by the user on 2026-12-27. `NOTICE.txt` says what covers which folder and which pictures are partly made from the game's: add new ones there. All three belong into the zip, `src/` doesn't: `NOTICE.txt` says where the source is, keep that line. Never add code or art under the GPL or "no derivatives".

The mod is published at https://github.com/r3b311i0n/stellar-visuals (branch `master`). Only the user publishes. Everything in it is public: never write the user's hardware, real name, email or paths of their computer into files or commit messages.
1. Raise the version in `mod_info.json` and `stellar_visuals.version` (there also twice in `directDownloadURL`), and add it at the top of `changelog.txt` (the line has to begin with `Version`, LunaLib shows the file in the game).
2. Build, commit, then `python tools/make_release.py`. It checks everything and makes `build/release/Stellar-Visuals-<version>.zip`. What stays out of the zip is in its list `LEAVE_OUT`.
3. The user pushes and adds the zip to a release with the tag `v<version>`. Never rename the zip: the version file names it. Push `master` and make the release right after each other, because games read the new version from `master`.
- Once there is a forum thread or a Nexus page, add `modThreadId` or `modNexusId` to `stellar_visuals.version`.
