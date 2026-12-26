# Atmosphere

Client-side mod for Minecraft Java 26.4.1 on Fabric. It brings the effects of the Atmosphere resource pack that
need Polytone there, without Polytone: sky, fog and cloud colours per biome, soft clouds with the sun's and the
moon's light on them, dust and sandstorms, haze in the Nether, the End and five Overworld biomes, rain rings on
water, rain and bubbles in the colour of their biome, and the End Veil sky. The amounts, speeds, colours and lifetimes are the pack's numbers; textures,
sounds, shaders and texts are the pack's files. The code is written for this mod from those numbers and from the
game's own particle code; it contains no code of Polytone.

The sandstorm was rewritten on 25 December 2026 and the other effects added the same day. Everything compiles
against the game and passes the checks listed in [TESTING.md](TESTING.md). Only the grains and End Veil have been
tried in the game so far; the haze, the sky and fog colours and the clouds have not.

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
- **Ground grains.** In rain and thunder, grains hop off the same blocks in the colour of the block, fall back and
  drift on along the ground with the wind until they fade. A wall ends them.
- Grains are single pixels of a block texture. Those in the air take the colour of their biome (desert, badlands,
  wooded badlands, savanna) with a little variation. All of them are lit by the game's light and fade into its fog.

- **Tumbleweeds.** In a thunderstorm, dead bushes roll with the wind over sand and red sand in deserts and
  badlands: at most eight at a time, never two close together. They use the game's dead bush texture.
- **Wind.** A soft wind sounds in rain, a strong one in thunder; in clear weather dry grass rustles now and then.

- **Rain rings.** Where rain lands on still water under open sky, rings grow on the surface in place of the game's
  drops, more of them the harder it rains.
- **Rain look.** Slimmer, lighter rain streaks, and rain drops in a colour per biome (greenish in swamps).
- **Water-coloured bubbles.** Bubbles take the water colour of the biome they are in.
- **End Veil.** An End sky with drifting nebulae and twinkling stars. It is rendered natively, with its own shader pipeline, including when Essential is installed. Iris shader packs take priority. Where the resource pack has thin, low pillars of light that stay in place, the mod has soft curtains of light around the horizon: irregular columns that drift slowly, pass each other and slowly change their width and height, and end at most 30 degrees above and below the horizon. Their look follows the End beams of the shader pack Complementary Unbound; the code is the mod's own. The End's flashes light the veil from behind: the nebulae around a flash brighten in their own colours, the flash itself shows through where the veil is thin, and the stars stay in front. The game's own flash picture, which it draws on top of the sky, is left out while End Veil is on; the flash's light on the world and its sound are the game's.

- **Nether haze.** Coloured puffs in the air of the five Nether biomes, each in its own colour and strength. A
  puff has the colour of the biome it stands in, so flying from one biome into the next brings none of the old
  colour along (in the resource pack a puff keeps the colour of the place it was started from).
- **End haze.** Pink puffs two and a half blocks above end stone.
- **Overworld haze.** A light haze a few blocks above the ground in swamps, sulfur caves and ice caves, and a low
  mist on the ground in the pale garden and in mangrove swamps.
- Haze puffs fade in and out, fade near you and far away, are lit by the game's light and fade into its fog. More
  of them start ahead of you while you move fast. While the mod Atmospherics is installed, the haze is left to it
  and the three switches are not shown.

- **Sky, fog and colours.** Sky, fog and cloud colours for every biome by time of day, rain and thunder, the fog
  distances, the brightness of the stars (also a few by day) and an orange sunrise. The game blends between biomes
  and over time as it does with its own values. Left to the mod Atmospherics while that is installed.
- **Haze ring.** A soft band of colour around the horizon, per biome, with a violet tint at dusk and dawn and the
  twilight colour on the sun's side. It came from Presentation Tweaks (its sky fade) on 25 December 2026. Left to
  Atmospherics while that is installed. At dusk and dawn the ring is higher and lasts longer than in the resource
  pack: its top rises to 45 degrees (the pack: 30), the violet tint runs from 11500 to 13500 and from 22000 to
  24000 ticks of the day (the pack: 12000 to 13500 and 22000 to 23500), and the twilight colour from 11300 to
  13300 and from 23100 to 1100 (the pack: 11800 to 13300 and 23100 to 600). The fog's own colours are the pack's.
- **Sun and moon in the rain.** In rain the sun and the moon stay faintly visible; in a thunderstorm they go out.
- **Black rain.** In the pale garden the rain and its splashes are dark grey, almost black. These two came from
  Presentation Tweaks as well and work beside Atmospherics.
- **Soft clouds.** The game's clouds with soft edges and smooth sides.
- **Sun and moon light on the clouds.** The sun and the moon light up the clouds around them; less in rain. The
  light is part of the soft clouds, so those are used while it is on.

Not in this version: the pack's band of fog colour at the horizon (its sky shader) and its number and size of
stars; the game's own are used. The pack's cloud blur exists only for Minecraft 26.1.2 and 26.2.

## Settings

The storm is on after installing. The settings screen opens from Mod Menu's Configure button or with
`/atmosphere settings`. Its names and descriptions are those of the Atmosphere resource pack, in 17 languages.

| Setting | Values | Kept in |
| --- | --- | --- |
| Sky, fog and colours | on, off | resource pack inside the mod |
| Haze ring | on, off | `haze_ring` in `config/atmosphere.properties` |
| Sun and moon in the rain | on, off | `sun_in_rain` in the file |
| Black rain | on, off | `black_rain` in the file |
| Soft clouds | on, off | `soft_clouds` in the file |
| Sun and moon light on the clouds | on, off | `cloud_light` in the file |
| Rain look | on, off | resource pack inside the mod |
| Rain rings on water | on, off | `rain_rings` in `config/atmosphere.properties` |
| Dust and sandstorms | on, off | `sandstorm` in the file |
| Storm grains | 0 to 100 % | `storm_grains` in the file |
| Ground grains | 0 to 100 % | `ground_grains` in the file |
| Floating dust | 0 to 100 % | `floating_dust` in the file |
| Water-coloured bubbles | on, off | resource pack inside the mod |
| Nether haze | on, off | `nether_haze` in the file |
| End haze | on, off | `end_haze` in the file |
| Overworld haze | on, off | `overworld_haze` in the file |
| End Veil | on, off | resource pack inside the mod |
| End Veil's stars | texture, tables | `end_veil_stars` in the file, not on the settings screen |
| Dust and haze on the graphics card | tick, frame | `gpu_upload` in the file, not on the settings screen |
| The End flash with End Veil | veil, game | `end_flash` in the file, not on the settings screen |
| Settings for Atmospherics | on, off | resource pack inside the mod, off at first |

Rain look, bubbles and Atmospherics settings are carried as resource packs of their own. End Veil keeps the same
built-in pack ID as its on/off switch; the mod's named sky shader is always available, but runs only when that
switch is on.
Their switches on the settings screen put them into, or take them out of, the game's resource pack list and reload
the packs; they can also be switched in the game's Resource Packs screen. Everything but the Atmospherics settings
is on after installing.

End Veil changes only the End sky draw, not the shared vanilla shaders or the portal texture. It uses the same
procedural artwork and normalized game clock as the animated resource pack. Test the native and resource-pack
versions separately; an independently enabled resource pack can still replace the shared vanilla shaders.

End Veil's 3665 stars are two tables of numbers. With `end_veil_stars=texture`, the setting after installing, the mod
hands them to the shader as a small picture, one number in each pixel, read back exactly. With `end_veil_stars=tables`
they are part of the shader itself, as in the resource pack. Both draw the same sky, pixel for pixel. The picture is
there because a shader built for Vulkan fills its tables in again for every pixel unless the graphics driver removes
that, which can make the End sky very slow. The value `tables` is kept so the two can be compared: change the line in
`config/atmosphere.properties` and run `/atmosphere`, which reads the file again.

The dust in the air and the haze change once a tick. With `gpu_upload=tick`, the setting after installing, the mod
writes them to the graphics card once a tick and they stay there; a frame draws each kind in one call. With
`gpu_upload=frame` everything is written anew on every frame and drawn in many small calls, as the mod did before.
Both draw the same picture. The mod goes back to `frame` by itself, with a line in the log, when the graphics card
cannot read a buffer of that size in a shader or the new way fails. The value `frame` is kept to compare the two and
as a way out: change the line and run `/atmosphere`.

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
affected; the haze is not affected either.

Beside a Presentation Tweaks from before 25 December 2026, which still has the haze ring, black rain and the sun in
the rain itself, the mod leaves those three to it and does not show their switches.

If Polytone is installed and the Atmosphere resource pack with its own storm is loaded, the mod leaves dust, haze,
rain rings and colours to the pack, so nothing is drawn twice.

For the test, stand outdoors in a desert during a thunderstorm and keep the camera still. Each of the four parts
lasts 15 seconds; the first 3 seconds of each are left out. Frame times are the intervals between the game's world
render calls and include the whole game. The tick time covers only this mod's own work on the client tick.

## How it works

Storm grains, ground grains and tumbleweeds are ordinary particles of the game. The mod creates them on the client tick and hands
them to the game's particle engine, which ticks, lights and draws them and collides them with blocks. The grains
override none of the game's drawing methods, so AsyncParticles can use its fast drawing for them, and they count
against limits of their own (1,680 storm grains, 1,600 ground grains, 8 tumbleweeds) through the game's particle limit. To find the blocks
that give off grains, the mod looks at random blocks around the player each tick, as often and as far as the game
does for its own block effects. With rain rings alone (no desert, badlands or savanna near), those looks wait until
water can be in reach: twice a second the mod asks the chunk sections within 48 blocks whether their lists of blocks
hold water at all.

The dust in the air never touches a block, so nothing is simulated for it. A spawn is written down once: place,
speed, lifetime, colour and the light at its place. The vertex shader works out where its grains are in each frame.
Up to 5,400 open and 3,000 sheltered spawns are kept, four and three grains each; when full, the oldest gives way.
For the roofs, the mod keeps the height of every column within 64 blocks of the camera and hands it to the shader.
The grains are drawn after the game's main pass, depth-tested against the world, with the game's light map and fog.

A tick's spawns and height map are written once into a buffer on the graphics card, which the shader reads as a
buffer of texels (four 32-bit numbers each, the way the game's terrain shader reads its vertices). The buffers are
three in a ring, the game's own `MappableRingBuffer`, used as the game's cloud renderer uses it for its cloud
faces: a new tick goes into the next buffer, so a frame still being drawn from the last one is never written to.
A frame writes only the small block with the camera and the part of the tick that has passed. The haze puffs are
kept the same way.

Rain rings are game particles too, started from still water the same way and drawn flat on the surface. A ring
never moves, so it looks up the light at its place once a tick, not for each of its two sides on every frame. The game's
own rain drops and bubbles get their colour at the moment they are made, by five small mixins on those particle
classes; a rain drop over water is hidden while rain rings are on.

The End flash reaches End Veil's shader in a value the End sky draw has but does not use (the model offset of its
per-draw values): the direction of the flash, as long as the flash is strong. Without a flash that value is zero,
as the game leaves it, and the sky is exactly the one without this feature. With `end_flash=game` the game draws
its flash picture on top of the veil, as it did before.

The haze ring is four small meshes on a cylinder around the camera, made once; the band heights are set with the
transform. Each band is a list of triangles drawn with one call, two calls a frame and four while the twilight tint
is on, through a pipeline that is the game's sunrise pipeline with triangles in place of a fan.

Nothing hooks the game's particle engine. There are no calls into AsyncParticles and no worker threads. The world
is only read on the client tick and by the particles themselves; the drawing only sees finished, unchangeable
packets.

## Known limits

- The light of a grain in the air is the light at the place where it was spawned.
- The dust in the air is drawn after the game's main pass. With the game's improved transparency, water and other
  see-through blocks are drawn later and can cover grains in front of them.
- Shader packs have not been tried.

## Build from a local Modrinth installation

Run `java Build.java` at the repository root with the JDK 25 tools on PATH. The offline builder uses an existing
ModrinthApp installation with version `26.4.1-0.20.1`, Fabric API and Mod Menu 22 (for the Configure button). It searches the standard Windows and macOS
locations. For a custom location use `java Build.java "/path/to/ModrinthApp" "/path/to/fabric-api-0.170.0+26.4.1.jar"`.
It compiles, runs the checks in `TestDust`, `TestEndVeil`, `TestHaze`, `TestSky` and `TestClouds` with assertions and creates `build/atmosphere-0.1.0+26.4.1.jar`.
Only Atmosphere's code, shaders, textures, sounds, texts, its resource packs and metadata go into that jar.

## Tables and shaders taken from the resource pack

Two tools bring the pack's own files into the mod; both need the pack's repository beside this one.
`python3 tools/make_sky_table.py <pack>` turns the pack's sky, fog and cloud formulas into
`assets/vf_atmosphere/atmosphere/sky.json` and writes the expected values `TestSky` compares with.
`python3 tools/make_cloud_shaders.py <pack>` copies the pack's cloud shaders for Minecraft 26.4.1 under the mod's own
names. The cloud shaders are based on Fluffy Fancy Clouds by Water_puddle (MIT); the notice is in
`LICENSE-Fluffy-Fancy-Clouds.txt` and goes into the jar.

## Sounds

The nine wind sounds are cut from two Pixabay sound effects, "Wind Blowing" by SoundReality and "Strong desert
Wind" by VectorBy, used under the Pixabay Content License. Details are in
[LICENSE-Pixabay-sounds.txt](src/main/resources/LICENSE-Pixabay-sounds.txt), which is also in the jar.
