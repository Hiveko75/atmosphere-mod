#!/usr/bin/env python3
"""Reads the haze emitters of the Atmosphere resource pack again and compares them with the mod's table of hazes.

Run from this repository's folder: python3 tools/compare_haze_table.py <path to the pack's repository>

The pack starts its haze with particle emitters on air and End stone (Polytone block modifiers); the mod has the
same numbers in the table Haze.Kind in Haze.java. This tool takes the files a Minecraft 26.4.1 game gets (the
pack's own build plan, pack format 104), reads from every emitter its chance, the three numbers of its rate (start,
per block of distance squared, cap), the share it keeps, its size, colour, number and biomes and where the puff
starts above its block, and compares each with the table in the Java source. It also compares the limits and
lifetime of the four haze particles. It only reads; nothing is written.
"""
import importlib.util, json, os, re, sys

FORMAT = 104
NUMBER = r"([0-9.eE+-]+)"


def plan(pack):
    spec = importlib.util.spec_from_file_location("make_packs", os.path.join(pack, "tools", "make_packs.py"))
    make_packs = importlib.util.module_from_spec(spec)
    argv, sys.argv = sys.argv, [sys.argv[0]]
    sys.dont_write_bytecode = True
    spec.loader.exec_module(make_packs)
    files, overlays = make_packs.resource_plan()
    sys.argv = argv
    live = {directory for directory, first, last, setting in overlays if first <= FORMAT <= last}
    return {path: data for path, data in files.items() if path.split("/")[0] in live}


def emitters(files):
    found = []
    for path, data in sorted(files.items()):
        if "/polytone/block_modifiers/" not in path or "haze" not in path:
            continue
        for emitter in json.loads(data)["particle_emitters"]:
            found.append((path, emitter))
    return found


def read(emitter):
    count = emitter["count"]
    chance = float(emitter["chance"])
    head = re.match(r"r\.rand\(\) \* %s < \(" % NUMBER, count)
    assert head and float(head.group(1)) == chance, count[:60]
    rate = re.search(r"\? (?:%s \* )?min\(%s, %s \+ %s \* \(\(o\.x\(\) - p\.x\(\)\)" % (NUMBER, NUMBER, NUMBER, NUMBER), count)
    assert rate, count
    assert "* min(2.5, 1 + 2 * max(0, p.speed() - 0.08))" in count, count
    # The share kept is written in front of the rate (the End) or behind the whole condition (the Nether).
    behind = re.search(r": 0\) \* %s \? 1 : 0$" % NUMBER, count)
    assert not (rate.group(1) and behind), count
    keep = float(rate.group(1)) if rate.group(1) else float(behind.group(1)) if behind else 1.0
    # The Nether: none from height 160, half from 126.
    roof = "o.y() < 160 ?" in count and "* (o.y() < 126 ? 1 : 0.5)" in count
    assert roof or "o.y()" not in count, count
    lift = re.match(NUMBER, emitter["y"])
    return {
        "chance": chance, "cap": float(rate.group(2)), "start": float(rate.group(3)), "perBlock": float(rate.group(4)),
        "keep": keep, "roof": roof, "lift": float(lift.group(1)),
        "size": float(emitter["size"]) if "size" in emitter else None,
        "colour": tuple(float(emitter[c]) for c in ("red", "green", "blue")) if "red" in emitter else None,
        "number": int(float(emitter["custom"])) if "custom" in emitter else None,
        "biomes": emitter.get("biomes", []), "particle": emitter["particle"],
    }


def java_table():
    text = open("src/main/java/vf/atmosphere/Haze.java", encoding="utf-8").read()
    rows = {}
    for match in re.finditer(r"^\s+([A-Z_]+)\((\d+), Where\.(\w+), ([^)]*)\)[,;]", text, re.M):
        name, number, where, rest = match.groups()
        values = [float(v.strip().rstrip("f")) for v in rest.split(",")]
        rows[name] = {"number": int(number), "where": where, "chance": values[0], "start": values[1], "perBlock": values[2],
                      "cap": values[3], "keep": values[4], "size": values[5], "colour": tuple(values[6:9])}
    limits = {name: int(value) for name, value in re.findall(r"\b(\w+_LIMIT) = (\d+)[,;]", text)}
    limits["LIFE"] = int(re.search(r"static final float LIFE = (\d+);", text).group(1))
    # The roof rule as the mod has it, for the hazes of the Nether only.
    assert "if (where == Where.NETHER) rate *= y >= 160 ? 0 : y >= 126 ? 0.5 : 1;" in text
    return rows, limits, text


def main():
    files = plan(sys.argv[1])
    rows, limits, text = java_table()
    lifts = {"END": 2.5, "MIST": 0.5, "HAZE": 1.5, "NETHER": 1.5}
    seen, problems, compared = set(), [], 0
    for path, emitter in emitters(files):
        e = read(emitter)
        names = [b.split(":")[1].upper() for b in e["biomes"]]
        # The End's emitter covers all End biomes and is one row; the others are one row per biome.
        targets = ["THE_END"] if "THE_END" in names else names
        for name in targets:
            row = rows.get(name)
            if row is None:
                problems.append(f"{path}: no row {name} in Haze.Kind")
                continue
            seen.add(name)
            for key in ("chance", "start", "perBlock", "cap", "keep"):
                compared += 1
                if abs(row[key] - e[key]) > 1e-12:
                    problems.append(f"{name} {key}: pack {e[key]}, mod {row[key]}")
            compared += 1
            if e["roof"] != (row["where"] == "NETHER"):
                problems.append(f"{name}: the Nether's roof rule is {'in' if e['roof'] else 'not in'} the pack's emitter")
            compared += 1
            if lifts[row["where"]] != e["lift"]:
                problems.append(f"{name} starts {e['lift']} above its block in the pack, {lifts[row['where']]} in the mod")
            if e["size"] is not None:
                compared += 1
                if abs(row["size"] - e["size"]) > 1e-4:
                    problems.append(f"{name} size: pack {e['size']}, mod {row['size']}")
            if e["colour"] is not None:
                compared += 1
                if any(abs(a - b) > 1e-6 for a, b in zip(row["colour"], e["colour"])):
                    problems.append(f"{name} colour: pack {e['colour']}, mod {row['colour']}")
            if e["number"] is not None:
                compared += 1
                if row["number"] != e["number"]:
                    problems.append(f"{name} number: pack {e['number']}, mod {row['number']}")
            kind = e["particle"].split(":")[1]
            want = {"nether_haze": "NETHER", "end_haze": "END", "overworld_haze": "HAZE", "overworld_mist": "MIST"}[kind]
            compared += 1
            if row["where"] != want:
                problems.append(f"{name}: the pack's particle is {kind}, the mod's kind is {row['where']}")
    for name in rows:
        if name not in seen:
            problems.append(f"{name} is in Haze.Kind but no emitter of the pack names it")
    particles = {"nether_haze": "DEEP_LIMIT", "end_haze": "DEEP_LIMIT", "overworld_haze": "HAZE_LIMIT", "overworld_mist": "MIST_LIMIT"}
    for path, data in sorted(files.items()):
        name = os.path.basename(path)[:-5]
        if "/polytone/custom_particles/" in path and name in particles:
            particle = json.loads(data)
            compared += 2
            if int(particle["limit"]) != limits[particles[name]]:
                problems.append(f"{name} limit: pack {particle['limit']}, mod {limits[particles[name]]}")
            if int(particle["initializer"]["lifetime"]) != limits["LIFE"]:
                problems.append(f"{name} lifetime: pack {particle['initializer']['lifetime']}, mod {limits['LIFE']}")
    for problem in problems:
        print("DIFFERENT:", problem)
    print(f"{len(seen)} hazes of {len(rows)}, {compared} values compared, {len(problems)} different")
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
