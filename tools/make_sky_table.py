"""Turns the Atmosphere resource pack's sky, fog and cloud formulas into the table the mod reads.

Run from this repository's folder: python3 tools/make_sky_table.py <path to the pack's repository>

The pack keeps one formula per biome and value (sky colour, fog colour, fog distances, star brightness, sunrise
colour, cloud colour) in its biome files. This tool takes the files a Minecraft 26.4.1 game gets (the pack's own
build plan, pack format 104), turns each formula into a list of steps (operands first, then the operation) and
writes assets/vf_atmosphere/atmosphere/sky.json. It also works every formula out at a few times and weathers with
Python's own arithmetic and writes those results to src/test/resources/sky_expected.json, which TestSky compares
with what the mod's code gets from the steps.

Three tables: "sky" (Sky, fog and colours on), "sky_plain_clouds" (the same while neither Soft clouds nor the light
on the clouds is on: the cloud colour then carries no rain number) and "cloud_rain" (only the light on the clouds
is on: just the rain number in the cloud colour).
"""
import ast, importlib.util, json, os, random, re, sys

FORMAT = 104
ATTRIBUTES = ["sky_color", "fog_color", "fog_start_distance", "fog_end_distance", "star_brightness",
              "sunrise_sunset_color", "cloud_color"]
COLOURS = {"sky_color", "fog_color", "sunrise_sunset_color", "cloud_color"}
OPS = {ast.Add: "+", ast.Sub: "-", ast.Mult: "*", ast.Div: "/", ast.Mod: "%"}
CALLS = {"lerpColor": 3, "lerp": 3, "smoothstep": 3, "min": 2, "max": 2, "clamp": 3, "withAlpha": 2, "alpha": 1}


def python_form(text):
    return re.sub(r"0x([0-9A-Fa-f]{6})\b", r"C(0x\1)", text)


def steps(text):
    out = []

    def walk(n):
        if isinstance(n, ast.Constant) and isinstance(n.value, (int, float)):
            out.append(float(n.value))
        elif isinstance(n, ast.Name) and n.id == "v":
            out.append("v")
        elif isinstance(n, ast.Attribute) and isinstance(n.value, ast.Name) and n.value.id == "g" and n.attr == "rain":
            out.append("rain")
        elif isinstance(n, ast.UnaryOp) and isinstance(n.op, ast.USub):
            walk(n.operand)
            out.append("neg")
        elif isinstance(n, ast.BinOp) and type(n.op) in OPS:
            walk(n.left)
            walk(n.right)
            out.append(OPS[type(n.op)])
        elif isinstance(n, ast.Call) and isinstance(n.func, ast.Attribute) and n.func.attr == "dayTime" and not n.args:
            out.append("time")
        elif isinstance(n, ast.Call) and isinstance(n.func, ast.Name) and n.func.id == "C":
            out.append("#%06X" % n.args[0].value)
        elif isinstance(n, ast.Call) and isinstance(n.func, ast.Name) and n.func.id in CALLS and len(n.args) == CALLS[n.func.id]:
            for a in n.args:
                walk(a)
            out.append(n.func.id)
        else:
            raise SystemExit("make_sky_table.py: a formula has a part this tool does not know: " + ast.dump(n)[:200] + " in " + text[:120])

    walk(ast.parse(python_form(text), mode="eval").body)
    return out


def constant(value):
    if isinstance(value, str):
        if not re.fullmatch(r"#[0-9A-Fa-f]{6}", value):
            raise SystemExit("make_sky_table.py: not a colour: " + value)
        return ["#" + value[1:].upper()]
    return [float(value)]


# The same arithmetic as the mod's, written a second time for the expected values.
def C(v):
    return [((v >> 16) & 255) / 255.0, ((v >> 8) & 255) / 255.0, (v & 255) / 255.0, 0.0]


def lerpColor(a, b, t):
    t = max(0.0, min(1.0, t))
    return [x + (y - x) * t for x, y in zip(a, b)]


def lerp(a, b, t):
    return a + (b - a) * t


def smoothstep(e0, e1, x):
    t = max(0.0, min(1.0, (x - e0) / float(e1 - e0)))
    return t * t * (3 - 2 * t)


def clamp(x, lo, hi):
    return max(lo, min(hi, x))


def withAlpha(c, a):
    return [c[0], c[1], c[2], a]


def alpha(c):
    return c[3]


def timesColor(a, b):
    return [x * y for x, y in zip(a, b)]


class G:
    def __init__(self, time, rain):
        self.time, self.rain = time, rain

    def dayTime(self):
        return self.time


def expected(text, time, rain, v):
    return eval(python_form(text), {"C": C, "lerpColor": lerpColor, "lerp": lerp, "smoothstep": smoothstep, "min": min,
                                    "max": max, "clamp": clamp, "withAlpha": withAlpha, "alpha": alpha, "timesColor": timesColor,
                                    "g": G(time, rain), "v": v, "__builtins__": {}})


def main():
    pack = sys.argv[1]
    spec = importlib.util.spec_from_file_location("make_packs", os.path.join(pack, "tools", "make_packs.py"))
    make_packs = importlib.util.module_from_spec(spec)
    argv, sys.argv = sys.argv, [sys.argv[0]]
    spec.loader.exec_module(make_packs)
    files, overlays = make_packs.resource_plan()
    sys.argv = argv
    prefix = "assets/minecraft/polytone/biome_modifiers/"

    def biome_files(names):
        found = {}
        for directory, first, last, setting in overlays:     # later overlays win
            if directory in names and first <= FORMAT <= last:
                for path, data in files.items():
                    if path.startswith(directory + "/" + prefix):
                        found[path[len(directory) + 1 + len(prefix):-5]] = json.loads(data)
        return found

    fog = biome_files({"fog", "fog_26_2_up", "fog_26_3_up", "fog_26_4"})
    plain = dict(fog)
    plain.update(biome_files({"cloud_number_off", "cloud_number_off_26_2_up", "cloud_number_off_26_3_up", "cloud_number_off_26_4"}))
    rain_only = biome_files({"cloud_rain", "cloud_rain_26_2_up", "cloud_rain_26_3_up", "cloud_rain_26_4"})

    programs, index, sources = [], {}, []

    def program(code, source):
        key = json.dumps(code)
        if key not in index:
            index[key] = len(programs)
            programs.append(code)
            sources.append(source)
        return index[key]

    def table(biomes):
        out = {}
        for name in sorted(biomes):
            modifiers = biomes[name].get("attributes_modifiers", {})
            unknown = set(biomes[name]) - {"attributes_modifiers"} | set(modifiers) - {"base", "post_process"}
            if unknown:
                raise SystemExit("make_sky_table.py: %s has parts this tool does not know: %s" % (name, sorted(unknown)))
            post = modifiers.get("post_process", {})
            base = modifiers.get("base", {})
            entry = {}
            for key in list(post) + list(base):
                if not key.startswith("minecraft:visual/") or key[17:] not in ATTRIBUTES:
                    raise SystemExit("make_sky_table.py: %s sets %s, which this tool does not know" % (name, key))
            for attribute in ATTRIBUTES:
                key = "minecraft:visual/" + attribute
                if key in post and isinstance(post[key], dict):
                    # {"modifier": "multiply", "argument": formula}: the value so far times the formula's colour
                    if set(post[key]) != {"modifier", "argument"} or post[key]["modifier"] != "multiply" or attribute not in COLOURS:
                        raise SystemExit("make_sky_table.py: %s has a modifier this tool does not know: %s" % (name, post[key]))
                    entry[attribute] = program(["v"] + steps(post[key]["argument"]) + ["timesColor"],
                                               "timesColor(v, %s)" % post[key]["argument"])
                elif key in post:
                    entry[attribute] = program(steps(post[key]), post[key])
                elif key in base and attribute != "sky_color":
                    # A biome's own value that no formula replaces. The game changes none of these afterwards in
                    # the Nether and the End, so the mod sets them as the final value.
                    entry[attribute] = program(constant(base[key]), None)
                # A base sky colour under a sky colour formula has no effect: the formula does not read it.
                elif key in base and key not in post:
                    raise SystemExit("make_sky_table.py: %s has a base sky colour without a formula" % name)
            out["minecraft:" + name] = entry
        return out

    tables = {"sky": table(fog), "sky_plain_clouds": table(plain), "cloud_rain": table(rain_only)}
    doc = {"attributes": ATTRIBUTES, "programs": programs, "tables": tables}
    target = "src/main/resources/assets/vf_atmosphere/atmosphere/sky.json"
    with open(target, "w", encoding="utf-8", newline="\n") as f:
        json.dump(doc, f, separators=(",", ":"))
        f.write("\n")

    rng = random.Random(7)
    cases = []
    for i, source in enumerate(sources):
        if source is None:
            continue
        colour = any(i == entry.get(a) for t in tables.values() for entry in t.values() for a in COLOURS)
        for time in (0, 6000, 11999, 12350, 12900, 13400, 18000, 22050, 22700, 23300, 23800, rng.randrange(24000)):
            for rain in (0.0, 0.02, 0.2, 0.5, 0.77, 1.0):
                v = [rng.random(), rng.random(), rng.random(), rng.random()] if colour else rng.choice([0.0, 0.04, 0.05, 0.5, 1.0])
                value = expected(source, time, rain, v)
                cases.append([i, time, rain, v, value])
    rng.shuffle(cases)
    cases = cases[:1500]
    with open("src/test/resources/sky_expected.json", "w", encoding="utf-8", newline="\n") as f:
        json.dump(cases, f, separators=(",", ":"))
        f.write("\n")
    print("%d programs, tables: %s, %d expected values" % (len(programs), {k: len(v) for k, v in tables.items()}, len(cases)))


if __name__ == "__main__":
    main()
