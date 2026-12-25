# Atmosphere

Client-side mod for Minecraft Java 26.4.1 on Fabric. It draws dust and sandstorms in deserts, badlands and savannas
and needs no Polytone. The storm follows the one in the Atmosphere resource pack: the amounts, speeds, colours and
lifetimes are the pack's numbers. The code is written for this mod from those numbers and from the game's own
particle code; it contains no code of Polytone.

This version was rewritten on 25 December 2026. It compiles against the game and passes the checks listed in
[TESTING.md](TESTING.md), but it has not been tried in the game yet.

See the [project roadmap](ROADMAP.md) for what comes next.

## What you see

- **Wind.** It blows roughly towards the west, swings slowly and gusts. Its speed is 0.12 blocks per tick in clear
  weather, 0.36 in full rain and 0.61 in a full thunderstorm, give or take the gusts. It depends only on the world's
  game time, so every player in a world sees the same wind.
- **Dust in the air.** Fine grains float around you, also in clear weather; many more in rain, most in thunder. They
  are spawned ahead of you when you move and upwind of you. Under a roof they are hidden, except those whose path
  leads from open sky under cover: they fly on until a block is in the way.
- **Storm grains.** Grains that fly with the wind 1.5 to 13 blocks above sand, red sand, terracotta, coarse dirt and
  savanna grass under open sky. A wall stops them; they slide down it and fade.
- **Ground grains.** In rain and thunder, grains hop off the same blocks in the colour of the block and fall back.
- Grains are single pixels of a block texture. Those in the air take the colour of their biome (desert, badlands,
  wooded badlands, savanna) with a little variation. All of them are lit by the game's light and fade into its fog.

- **Tumbleweeds.** In a thunderstorm, dead bushes roll with the wind over sand and red sand in deserts and
  badlands: at most eight at a time, never two close together. They use the game's dead bush texture.
- **Wind.** A soft wind sounds in rain, a strong one in thunder; in clear weather dry grass rustles now and then.

Not in this version: the pack's other effects (haze, rain rings, sky, fog, clouds).

## Settings

The storm is on after installing. The settings screen opens from Mod Menu's Configure button or with
`/atmosphere settings`. Its names and descriptions are those of the Atmosphere resource pack, in 17 languages.

| Setting | Values | In `config/atmosphere.properties` |
| --- | --- | --- |
| Dust and sandstorms | on, off | `sandstorm` |
| Storm grains | 0 to 100 % | `storm_grains` |
| Ground grains | 0 to 100 % | `ground_grains` |
| Floating dust | 0 to 100 % | `floating_dust` |
| Settings for Atmospherics | on, off | not in the file: a resource pack inside the mod |

**Settings for Atmospherics** is only shown while the mod Atmospherics is installed. The mod carries the Atmosphere
pack's settings for Atmospherics as a resource pack of its own, off at first. Switching it on puts that pack into
the game's resource pack list and reloads the packs; Atmospherics then takes the settings over when you join a
world, once for each new version of them. It can also be switched in the game's Resource Packs screen.

| Client command | Effect |
| --- | --- |
| `/atmosphere` | Reads the settings file again and shows whether the storm is on |
| `/atmosphere settings` | Opens the settings screen |
| `/atmosphere on`, `/atmosphere off` | Switches the storm and saves that |
| `/atmosphere test` | Measures one minute: dust off, on, on, off. Results go to `logs/latest.log` |

The game's Particles setting applies to storm and ground grains the way it does with the resource pack: Decreased
drops one in three, Minimal leaves about one in fifteen. The dust in the air has its own amount setting and is not
affected.

If Polytone is installed and the Atmosphere resource pack with its own storm is loaded, the mod leaves the dust to
the pack, so there are never two storms at once.

For the test, stand outdoors in a desert during a thunderstorm and keep the camera still. Each of the four parts
lasts 15 seconds; the first 3 seconds of each are left out. Frame times are the intervals between the game's world
render calls and include the whole game. The tick time covers only this mod's own work on the client tick.

## How it works

Storm grains, ground grains and tumbleweeds are ordinary particles of the game. The mod creates them on the client tick and hands
them to the game's particle engine, which ticks, lights and draws them and collides them with blocks. The grains
override none of the game's drawing methods, so AsyncParticles can use its fast drawing for them, and they count
against limits of their own (1,680 storm grains, 1,600 ground grains, 8 tumbleweeds) through the game's particle limit. To find the blocks
that give off grains, the mod looks at random blocks around the player each tick, as often and as far as the game
does for its own block effects.

The dust in the air never touches a block, so nothing is simulated for it. A spawn is written down once: place,
speed, lifetime, colour and the light at its place. The vertex shader works out where its grains are in each frame.
Up to 5,400 open and 3,000 sheltered spawns are kept, four and three grains each; when full, the oldest gives way.
For the roofs, the mod keeps the height of every column within 64 blocks of the camera and hands it to the shader.
The grains are drawn after the game's main pass, depth-tested against the world, with the game's light map and fog.

There are no mixins, no calls into AsyncParticles and no worker threads. The world is only read on the client tick
and by the grains themselves; the drawing only sees finished, unchangeable packets.

## Known limits

- The light of a grain in the air is the light at the place where it was spawned.
- The dust in the air is drawn after the game's main pass. With the game's improved transparency, water and other
  see-through blocks are drawn later and can cover grains in front of them.
- Shader packs have not been tried.

## Build from a local Modrinth installation

Run `java Build.java` at the repository root with the JDK 25 tools on PATH. The offline builder uses an existing
ModrinthApp installation with version `26.4.1-0.20.1`, Fabric API and Mod Menu 22 (for the Configure button). It searches the standard Windows and macOS
locations. For a custom location use `java Build.java "/path/to/ModrinthApp" "/path/to/fabric-api-0.170.0+26.4.1.jar"`.
It compiles, runs the checks in `TestDust` with assertions and creates `build/atmosphere-0.1.0+26.4.1.jar`.
Only Atmosphere's code, shader, texture, sounds, texts and metadata go into that jar.

## Sounds

The nine wind sounds are cut from two Pixabay sound effects, "Wind Blowing" by SoundReality and "Strong desert
Wind" by VectorBy, used under the Pixabay Content License. Details are in
[LICENSE-Pixabay-sounds.txt](src/main/resources/LICENSE-Pixabay-sounds.txt), which is also in the jar.
