# Stellar Visuals

A [Starsector](https://fractalsoftworks.com/) utility mod that redraws stars, planets, space and combat effects.

![A yellow star without and with Stellar Visuals](docs/images/star-surfaces.webp)

- [Features](#features)
- [What changes, in detail](#what-changes-in-detail)
- [What stays the same](#what-stays-the-same)
- [Installation](#installation)
- [Settings](#settings)
- [License](#license)

## Features

**Stars**
- New star surfaces that slowly boil, each kind of star in its own way
- Moving coronas and arcs of gas at the edge of stars
- Solar flares that erupt, curl and tear apart
- Ion storms at hot gas giants such as Aka Mainyu that rise from the planet and roll up in whorls, with a faint, harmless tail behind it
- Gas that flows between two stars close to each other, wide and torn from blue giants, a narrow stream from all others
- Black holes with a swirling disc that bend the sky behind them, and 1 to 3 rare golden "Gargantuas" per game
- Neutron stars with a glowing crust and a smooth haze

**Planets**
- Gas and ice giants in many looks instead of one per type, with drifting clouds and a few great storms
- Aka Mainyu always turns the same, burning side to its star, as its description says, and the clouds of Eventide drift more slowly
- Shadows of planets on their rings and asteroid belts, and moons that go dark behind their planet
- Magnetic fields as fine lines in the wind of the star, and as ropes of gas around stars
- Auroras that move around the magnetic poles
- City lights on every known colony, including your own, that grow with it and go dark when it falls

**Space**
- Detailed asteroids on the map and in combat, with dust and chips when they are hit
- Finer rings of dust and ice
- Sharper nebula clouds in all colors, on the map and in battle

**Hyperspace and travel**
- Sharper hyperspace clouds without the white points that looked like stars
- Lightning in storms, and a bolt to each visible fleet that a storm strikes
- Jumps that bend space, and a short flight through the wormhole instead of the static
- Brighter, finer trails behind fleets

**Combat**
- Ship explosions with boiling fire, soot, embers and burning pieces, each with a different shape and sized by the ship
- Fire and a thin ring at the blasts of torpedoes and mines
- Small bursts of fire for missiles that are shot down, glowing gas for decoy flares
- Flickering engine flames for ships, fighters and missiles, most modded ones included
- Sparks, smoke and glowing metal where weapons hit
- New muzzle flashes, and light where beams leave their weapon
- Shields that react to hits, show high flux at their edge and break apart when they overload
- Smoke and glowing holes on badly damaged ships
- Disabled weapons that you recognize at a glance

Nearly all of these can be turned off or made weaker or stronger in the [settings](#settings).

## What changes, in detail

"Without Stellar Visuals" always means the game **with** the mods that Stellar Visuals requires. What GraphicsLib and Unknown Skies add is part of that side.

The pictures and clips come from this mod's own preview tool, not from the running game. It draws our side with the mod's real shaders, code and pictures, and rebuilds the other side from the game's own pictures, data and rules. Brightness and surroundings can differ a little in the game.

### Star surfaces

*Drawn today by the game, and by Unknown Skies for most generated stars.*

The game's own stars are pale discs with one still picture per color. They now have new, more detailed pictures in deeper colors, a corona of moving rays, and arcs of gas at their edge (see the clip at the top). Stars of the same type get different pictures.

Surfaces also boil, as on real stars. Yellow and orange stars are lively, red giants have a few huge, slow cells, brown dwarfs have slow bands of cloud, and white and blue stars have small, fine cells.

![A red giant, a white star and a brown dwarf](docs/images/star-kinds.webp)

Unknown Skies keeps its own star pictures. They get the same movement, corona and arcs:

![A star of Unknown Skies without and with Stellar Visuals](docs/images/star-unknown-skies.webp)

### Solar flares

*Drawn today by the game.*

The game's flares are stretched streaks that get brighter and fade. Now gas climbs away from the star, streams outwards, tears off, curls and dissolves. Its first rays appear as soon as a flare begins, because it is already dangerous then. Where and how much a flare harms your fleet has not changed. The clip is sped up six times.

![A solar flare without and with Stellar Visuals](docs/images/solar-flares.webp)

### Black holes

*Drawn today by the game.*

Instead of a still purple glow, a disc of gas swirls around the hole. 1 to 3 black holes per game are white-gold like Gargantua in the film *Interstellar*. You can also choose one look for all of them. The map icons match the new look.

They also bend the light of the sky behind them, so stars and clouds of gas stretch into arcs around the hole and stream past while you fly. Everything on the map stays where it is.

![Black holes without and with Stellar Visuals](docs/images/black-holes.webp)

### Neutron stars

*Drawn today by the game.*

The plain white ball has a blue-white crust with fine, glowing cracks. Instead of the rays around it, a smooth haze shows where the star harms your fleet.

![A neutron star without and with Stellar Visuals](docs/images/neutron-stars.webp)

### Gas between close stars

*New. The game shows nothing between two stars.*

If two stars are close to each other, the denser one pulls gas off the other. Blue giants lose wide, torn clouds, all others a narrow stream. This works in generated systems too, because only the kind, size and place of the stars decide. The gas is harmless.

![Gas flows from a blue giant to a black hole, without and with Stellar Visuals](docs/images/gas-streams.webp)

### Gas and ice giants

*Drawn today by the game (first and third from the left) and by Unknown Skies (the other three).*

Today there is one picture for each type. Now each giant gets one of several looks, and it keeps that look for the whole game. 1 to 3 gas giants per game have a great storm. Well-known giants such as Barad keep their familiar colors.

![Gas and ice giants without and with Stellar Visuals](docs/images/giants.webp)

Their clouds drift with the wind. That is slow in the game, so this clip runs 20 times as fast:

![Drifting clouds of a gas giant](docs/images/giant-clouds.webp)

### Aka Mainyu and ion storms

*Drawn today by the game.*

The description of Aka Mainyu calls it tidally locked, but in the game it spins like any other planet. Now it always turns the same, burning side to its star. Its ion storm rises from the planet and rolls up in whorls, as do those of other hot gas giants. The faint tail behind the planet is harmless, and where a storm harms your fleet has not changed.

![Aka Mainyu and its ion storm without and with Stellar Visuals](docs/images/ion-storms.webp)

### Shadows

*New. In the game, rings are lit evenly and moons stay bright behind their planet.*

Planets cast a shadow on their own rings and asteroid belts, and moons go dark while they pass through it. How long and how soft a shadow is follows from the size of the star. Hidden caches get exactly as dark as the asteroids around them. The clip is sped up ten times.

![A moon passes through the shadow of a ringed planet, without and with Stellar Visuals](docs/images/shadows.webp)

### Magnetic fields and auroras

*Drawn today by the game.*

Fields used to be a blurry ring. Now they are fine lines that follow the planet's own magnetic poles. The wind of the star presses them together on one side and draws them out behind the planet. Magnetic storms throw the lines about in the same area where they hide your fleet, and stay clearly brighter than the calm field.

![A magnetic field with a storm, without and with Stellar Visuals](docs/images/magnetic-fields.webp)

Fields around stars are loose ropes of gas. A strong storm whips them outwards until they tear, and the torn-off piece flies away:

![A magnetic storm around a star, without and with Stellar Visuals](docs/images/magnetic-ropes.webp)

Planets with a magnetic field and air also have auroras that move around the poles. They are strongest at night, and get brighter in a storm.

![An aurora without and with Stellar Visuals](docs/images/auroras.webp)

### City lights

*Drawn today by the game, for about 20 worlds.*

Every colony you know about is lit up at night, including your own. Cities follow coasts and plains, roads connect them, and they grow with the colony. They go dark when the colony is bombed or falls. Worlds that had lights keep their color. Jangala is at the top, Chicomoztoc below. Hidden colonies are never lit, so nothing is given away.

![Jangala and Chicomoztoc at night without and with Stellar Visuals](docs/images/city-lights.webp)

### Asteroids

*Drawn today by the game.*

New rocks of stone, metal, ice and dark material are lit by the star or the sun of the battlefield. Clusters also have dust and small rocks. In combat they throw off dust and chips when they are hit. Hitboxes, hit points and mass are the same.

![Asteroids on the map and in combat without and with Stellar Visuals](docs/images/asteroids.webp)

### Rings of dust and ice

*Drawn today by the game.*

Rings have finer grains and strands, and match the new asteroids. Brightness and layout stay close to what you know. The discs around black holes are made of the same rings.

![Rings without and with Stellar Visuals](docs/images/rings.webp)

### Nebulas

*Drawn today by the game.*

Clouds have real billows and folds instead of a blur. Their outline, opacity and overall color are the same, so you can still judge where your fleet is slowed down and hidden.

![Nebulas in three colors without and with Stellar Visuals](docs/images/nebulas.webp)

### Hyperspace and its storms

*Drawn today by the game.*

Hyperspace clouds are sharper too. The white points that looked like stars but swayed with the gas are now only a faint glow.

![Hyperspace clouds without and with Stellar Visuals](docs/images/hyperspace.webp)

Storms used to be a flashing patch of cloud. Now about every third flash has a bolt of lightning, and a storm that strikes a visible fleet sends a bolt to it. When storms strike and how much damage they do has not changed.

![Lightning in a hyperspace storm without and with Stellar Visuals](docs/images/storms.webp)

### Jumps

*Drawn today by the game.*

A transverse jump opens a round wormhole that shows what lies behind it. Ships shrink into it one by one, instead of just fading away. At jump points and gates the game's own opening stays, and space trembles around it.

![A transverse jump without and with Stellar Visuals](docs/images/jump.webp)

When your own fleet jumps, a short flight through the wormhole replaces the static. It is also much darker than the static.

![Your own jump into a star system without and with Stellar Visuals](docs/images/jump-screen.webp)

### Fleet trails

*Drawn today by the game.*

Each trail has a bright core in a glow of fine strands. Colors and lengths are the same.

![Fleet trails without and with Stellar Visuals](docs/images/fleet-trails.webp)

### Ship explosions

*Drawn today by the game, with a white glow from GraphicsLib.*

Instead of one large white glow you see a short flash, a thin ring, then a ball of boiling fire that cools from white-gold to orange, breaks up into smoke and embers and throws off burning pieces. No two explosions have the same shape. The size of the ship decides the size of the fire. Ships larger than the game's own, such as super-capitals from mods, end in one huge explosion for the whole ship.

![An exploding Onslaught without and with Stellar Visuals](docs/images/ship-explosion.webp)

### Torpedoes and missiles

*Drawn today by the game.*

Blasts of torpedoes and mines also have fire and a thin ring that ends where the damage ends. Flak keeps its look.

![The blast of a Reaper without and with Stellar Visuals](docs/images/torpedo.webp)

Missiles that are shot down end in a quick burst of fire in place of the game's soft puff, which hung around much longer. Decoy flares become a little glowing gas, so you can tell them from warheads.

![Missiles that are shot down without and with Stellar Visuals](docs/images/missiles.webp)

### Engines

*Drawn today by the game.*

Flames flicker, taper to a point and show how hard the engines work. Every ship keeps its colors. Fighters and missiles have them too, and so do ships from other mods, unless their engines have a special look.

![The engines of an Eagle without and with Stellar Visuals](docs/images/engines.webp)

### Weapon hits, guns and beams

*Drawn today by the game.*

Hits on armor and hull throw sparks and smoke and leave a spot of glowing metal that cools down. The game's large glow at hits of guns is a quarter smaller, so that it hides less of the ship. This makes these hits less bright overall. You can bring the full size back in the settings.

![A Hellbore shell hits armor, without and with Stellar Visuals](docs/images/hits.webp)

Guns have a flash in the direction of the shot, and ballistic ones a little smoke.

![The muzzle flash of a Hellbore without and with Stellar Visuals](docs/images/muzzle-flash.webp)

Beams light up the lens they come from, which cools down after the shot, and leave sparks and hot metal at their target.

![A High Intensity Laser without and with Stellar Visuals](docs/images/beams.webp)

### Shields

*Drawn today by the game.*

The inside of the bubble stays plain, and everything happens at the edge. Hits push it in a little and send a wave to both sides, and it warms up where it was hit.

![A shield under fire without and with Stellar Visuals](docs/images/shields.webp)

From 70 percent flux on, loops of light rise at the edge, so you can see that a shield is close to its limit. An overload tears it to pieces. The arc it protects is exactly the one you see.

![A shield overloads without and with Stellar Visuals](docs/images/shield-overload.webp)

### Damaged ships

*Damage marks are drawn by the game, smoke at disabled weapons by GraphicsLib.*

Below half of its hull, thin smoke rises from a ship where its armor is gone, and hot metal glows in the holes. The game's damage marks stay. The smoke is thin on purpose, so that you can still aim and read the fight.

![A badly damaged Eagle without and with Stellar Visuals](docs/images/damaged-ship.webp)

GraphicsLib covers disabled weapons, and much of the ship, with dark smoke. Now the weapon itself turns black with small glowing cracks, and its smoke drifts off the ship.

![Disabled weapons without and with Stellar Visuals](docs/images/disabled-weapon.webp)

## What stays the same

- **Gameplay.** No damage, range, speed, hitbox, AI or economy value is changed.
- **Your save.** The mod adds nothing of its own to it. You can turn the mod off and go on playing.
- **Secrets.** Effects never reveal hidden fleets, colonies or black holes that you haven't found.
- **Omega, Threat and Dweller** ships and weapons keep their special looks.
- **Other mods.** Stars, planets, shields and engines that another mod gave a look of its own keep it. The one exception is Unknown Skies, which this mod builds on.
- **Sounds.**

## Installation

Made for Starsector **0.98.5a-RC10**. It needs these mods, all switched on in the launcher:

- LazyLib
- MagicLib
- GraphicsLib
- LunaLib
- Unknown Skies

Console Commands is optional: with it, `svfx_comet` lets a comet pass close to your fleet, and `svfx_comet off` takes it away.

Download the zip of the [latest release](https://github.com/r3b311i0n/stellar-visuals/releases/latest), unpack it, and put the `Stellar Visuals` folder into the `mods` folder of your Starsector installation and switch it on in the launcher. If an effect fails to load, for example because the graphics card can't draw it, the game's own look takes its place, and the reason is in `starsector.log`.

## Settings

Open LunaLib's settings menu in the game and choose Stellar Visuals. Each group of effects has a switch, a strength or both. Changes to combat effects apply from the next battle on.

| If you want to | Change |
|---|---|
| Speed up the map near stars | Turn off **Living Star Surfaces** first, then **Animated Stars** (also ends the bent sky around black holes), and set **Solar Flare Strength** to 0 |
| Speed up the map near giants | Turn off **Drifting Clouds** |
| Choose how black holes look | **Black Hole Style**: Mixed, Gargantua or Purple |
| Have lighter or no shadows on rings and moons | **Shadow Strength**: 1 is pitch black, 0 turns them off. They also need **New Asteroids on the Map** |
| Try comets, which are experimental and off by default | **Comet Chance**: how many of 100 star systems show one at any moment. 6.7 is about 1 in 15 |
| Have the game's full glow at hits of guns | Set **Size of the Old Hit Glow** to 1 |
| Have GraphicsLib's smoke at weapons back | Set **Smoke at Disabled Weapons** to 0 |
| Have the static at jumps back | Turn off **Fly Through the Wormhole** |

The new pictures of stars, nebula and hyperspace clouds, rings and map icons have no switch.

## License

- **Code:** [Mozilla Public License 2.0](LICENSE). You can use these files in your own mod. If you change them and publish the result, publish the source of the changed files too, under the same license.
- **Pictures** in `graphics` and `docs/images`: [CC BY-NC-SA 4.0](LICENSE-ART.txt). You can use and change them if you give credit, don't sell them and share your version under the same license.

Some pictures are partly based on the game's art or show the work of other modders. That part belongs to Fractal Softworks and the authors of those mods. [NOTICE.txt](NOTICE.txt) lists the details.

## Author

r3b311i0n
