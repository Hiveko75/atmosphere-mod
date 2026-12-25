"""Copies the Atmosphere resource pack's cloud shaders for Minecraft 26.4.1 into the mod.

Run from this repository's folder: python3 tools/make_cloud_shaders.py <path to the pack's repository>

The pack replaces the game's cloud shaders; the mod draws the clouds with pipelines of its own, so the files go
under the mod's own name: core/clouds_soft (Soft clouds) and core/clouds_lit (with the sun's and the moon's light).
Two things change on the way: the includes point to the mod's copies, and the sun angle and the day time, which
the pack takes from Polytone's block of values, come from the mod's block AtmosphereSky with the same two names.
The cloud shaders are based on Fluffy Fancy Clouds by Water_puddle (MIT, see LICENSE-Fluffy-Fancy-Clouds.txt).
"""
import importlib.util, os, re, shutil, sys

FORMAT = 104
OWN = {"atmosphere_globals.glsl", "atmosphere_weather.glsl", "atmosphere_cloud_light.glsl", "fluffy_soft_edges.glsl"}
GLOBALS = """// The two values the light on the clouds needs from the mod, filled in before the clouds are drawn.
layout(std140) uniform AtmosphereSky {
    float PolySunAngle;   // the game's sun angle in radians, minus a quarter turn
    float PolyDayTime;    // the Overworld clock in ticks (not wrapped at the end of a day)
};
"""


def main():
    pack = sys.argv[1]
    spec = importlib.util.spec_from_file_location("make_packs", os.path.join(pack, "tools", "make_packs.py"))
    make_packs = importlib.util.module_from_spec(spec)
    argv, sys.argv = sys.argv, [sys.argv[0]]
    spec.loader.exec_module(make_packs)
    files, overlays = make_packs.resource_plan()
    sys.argv = argv

    def pick(names):
        out = {}
        for directory, first, last, setting in overlays:     # later overlays win
            if directory in names and first <= FORMAT <= last:
                for path, data in files.items():
                    if path.startswith(directory + "/assets/minecraft/shaders/"):
                        out[path.split("/shaders/", 1)[1]] = data.decode() if isinstance(data, bytes) else data
        return out

    sets = {"clouds_soft": pick({"soft_clouds", "soft_clouds_26_4"}), "clouds_lit": pick({"cloud_light", "cloud_light_26_4"})}
    root = "src/main/resources/assets/vf_atmosphere/shaders"
    includes = {"atmosphere_globals.glsl": GLOBALS}

    def rewrite(text):
        def include(m):
            name = m.group(1)
            return "#include <vf_atmosphere:%s>" % name if name in OWN else m.group(0)
        text = re.sub(r"#include <minecraft:([^>]+)>", include, text)
        if "PolyGlobals" in text.replace("fills PolyGlobals", ""):
            raise SystemExit("make_cloud_shaders.py: a shader still names Polytone's block of values")
        return text

    for name, tree in sets.items():
        for path, text in tree.items():
            folder, file = path.split("/")
            if folder == "core":
                assert file in ("clouds.vsh", "clouds.fsh"), path
                with open(os.path.join(root, "core", name + file[-4:]), "w", encoding="utf-8", newline="\n") as f:
                    f.write(rewrite(text))
            else:
                assert folder == "include" and file in OWN, path
                new = rewrite(text)
                if includes.setdefault(file, new) != new:
                    raise SystemExit("make_cloud_shaders.py: %s differs between the two sets" % file)
    for file, text in includes.items():
        with open(os.path.join(root, "include", file), "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
    shutil.copyfile(os.path.join(pack, "LICENSE-Fluffy-Fancy-Clouds.txt"), "src/main/resources/LICENSE-Fluffy-Fancy-Clouds.txt")
    print({name: sorted(tree) for name, tree in sets.items()}, sorted(includes))


if __name__ == "__main__":
    main()
