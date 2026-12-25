#!/usr/bin/env python3
import csv
import io
import json
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import sscodex  # noqa: E402

GAME = Path(sscodex.CORE)
ROOT = Path(sscodex.GAME)
OUT = Path(__file__).resolve().parent.parent / "reference"


def sources():
    return [("core", Path(sscodex.CORE))] + [(name, Path(d)) for d, name, _ in sscodex.mod_list()]


def read_csv(path):
    if not Path(path).is_file():
        return []
    return [r for r in sscodex.read_csv(str(path)) if (r.get("id") or "").strip()]


def num(v):
    f = sscodex.num(v)
    if f is None:
        return None
    return int(f) if f.is_integer() else round(f, 2)


def weapons(srcs):
    out = {}
    for wid in sscodex.weapons_db()[0]:
        r = sscodex.analyse_weapon(wid, 1000)
        spec = sscodex.weapons_db()[1].get(wid, {})
        row = sscodex.weapons_db()[0][wid]
        if not r or not row.get("name") or spec.get("type") in (None, "DECORATIVE", "BUILT_IN", "SYSTEM", "LAUNCH_BAY", "STATION_MODULE"):
            continue
        tags = row.get("tags") or ""
        if "restricted" in tags or "nodrop" in tags and "SYSTEM" in tags:
            continue
        name = r["name"] + (" (" + wid + ")" if r["name"] in out else "")
        out[name] = {
            "id": wid, "mod": r["mod"], "size": r["size"], "slot": r["slot"], "damageType": row.get("type") or None,
            "op": num(r["op"]), "kind": r["kind"], "damagePerHit": num(r["hit"]), "dps": num(r["dps"]),
            "sustainedDps": num(r["sustainedDps"]), "fluxPerDamage": num(r["fluxPerDamage"]), "emp": num(r["emp"]),
            "range": num(r["range"]), "armorDpsVs1000": num(r["armorDps"]), "ammo": num(row.get("ammo")),
            "damagePerShot": num(row.get("damage/shot")), "fluxPerShot": num(row.get("energy/shot")),
            "fluxPerSecond": num(row.get("energy/second")),
            "role": row.get("primaryRoleStr") or None, "notes": "; ".join(r["notes"]) or None, "hints": row.get("hints") or None,
            "tier": num(row.get("tier")), "baseValue": num(row.get("base value")), "manufacturer": row.get("tech/manufacturer") or None,
        }
    return out


def hulls(srcs):
    out = {}
    for hid, h in sscodex.ships_db().items():
        r = h["row"]
        size = str(h["file"].get("hullSize") or "")
        if "restricted" in (r.get("hints") or "") or size in ("", "FIGHTER"):
            continue
        x = sscodex.ship_summary(hid)
        name = x["name"] + (" (" + hid + ")" if x["name"] in out else "")
        out[name] = {
            "id": hid, "mod": x["mod"], "skinOf": x["skinOf"], "module": hid in sscodex.module_hulls() or None, "size": x["size"], "designation": x["designation"] or None,
            "manufacturer": x["tech"] or None, "dp": num(x["dp"]), "suppliesPerMonth": num(x["suppliesMo"]),
            "hull": num(x["hull"]), "armor": num(x["armor"]), "flux": num(x["flux"]), "dissipation": num(x["dissipation"]),
            "op": num(x["op"]), "fighterBays": num(x["bays"]), "speed": num(x["speed"]), "shield": x["shieldType"],
            "shieldEfficiency": num(x["shieldEfficiency"]), "defense": x["defense"], "system": x["system"],
            "cargo": num(x["cargo"]), "fuel": num(x["fuel"]), "minCrew": num(x["minCrew"]), "maxCrew": num(x["maxCrew"]),
            "baseValue": num(x["baseValue"]), "builtInMods": x["builtInMods"] or None,
            "builtIn": (x["builtInWeapons"] + x["builtInWings"]) or None, "slots": x["slots"] or None,
        }
    return out


SIC_PLAYER_SKILLS = {"helmsmanship", "combat_endurance", "impact_mitigation", "damage_control", "field_modulation",
                     "target_analysis", "systems_expertise", "point_defense", "energy_weapon_mastery", "ballistic_mastery",
                     "gunnery_implants", "ordnance_expert", "polarized_armor", "missile_specialization"}


def sic_enabled():
    return any(mid == "second_in_command" for _, _, mid in sscodex.mod_list())


def vanilla_skills():
    zf = zipfile.ZipFile(GAME / "starfarer.api.zip")
    by_class = {}
    for n in zf.namelist():
        if n.startswith("com/fs/starfarer/api/impl/campaign/skills/") and n.endswith(".java"):
            src = zf.read(n).decode("utf-8", "ignore")
            consts = re.findall(r"public static (?:final )?(?:float|int) ([A-Z0-9_]+)\s*=\s*([-0-9.f]+)", src)
            by_class[Path(n).stem] = consts
    rows = read_csv(GAME / "data/characters/skills/skill_data.csv")
    apt = {}
    for r in rows:
        if "npc_only" in (r.get("tags") or "") or not r.get("tier"):
            continue
        apt.setdefault(r.get("aptitude") or "?", []).append(r)
    sic = sic_enabled()
    lines = ["## Player and officer skills (vanilla)", ""]
    if sic:
        lines += ["Second-in-Command is enabled. The player's skill tree is only the 14 combat skills marked [player]: no tiers, no",
                  "prerequisites, any order; 1 skill point each, Systems Expertise and Missile Specialization 2; 1 point every",
                  "2nd level. Skills marked [not obtainable] (vanilla Leadership, Technology, Industry) exist for nobody;",
                  "their roles are filled by executive officer aptitudes below. Officers learn combat skills as usual.",
                  "Second-in-Command rewrites some of these skills (e.g. Ordnance Expertise, Gunnery Implants): the numbers below",
                  "are vanilla constants, the exact in-game text is in game-skills.json.", ""]
    for r in rows:
        if "npc_only" in (r.get("tags") or "") or not r.get("tier") or r["id"].startswith("aptitude"):
            continue
        mark = ""
        if sic:
            if r["id"] in SIC_PLAYER_SKILLS:
                mark = " [player]"
            elif (r.get("admin") or "").strip().upper() == "TRUE":
                mark = " [administrators only]"
            else:
                mark = " [not obtainable]"
        cls = "".join(w.capitalize() for w in r["id"].split("_"))
        consts = by_class.get(cls) or by_class.get(r["name"].replace(" ", "")) or []
        c = ", ".join(f"{k}={v.rstrip('f')}" for k, v in consts[:14])
        lines.append(f"- **{r['name']}**{mark} (`{r['id']}`, tier {r.get('tier')}, {r.get('tags') or 'no tags'}): {c or 'see game text'}")
    return lines


def sic_skills(srcs):
    lines = ["", "## Second-in-Command executive officer aptitudes", ""]
    jars = []
    for _, d in srcs[1:]:
        for j in sorted(d.glob("jars/*.jar")):
            try:
                jars.append(zipfile.ZipFile(j))
            except Exception:
                pass

    def class_text(plugin):
        cls = (plugin or "").replace(".", "/") + ".class"
        for zf in jars:
            if cls in zf.namelist():
                text = []
                for m in re.findall(rb"[\x20-\x7e]{12,}", zf.read(cls)):
                    t = re.sub(r"^[^A-Za-z+\-*]+", "", m.decode()).replace("%%", "%")
                    if (" " in t and not t.startswith(("L", "(", "kotlin", "java", "com/", "org/")) and "/" not in t
                            and "Kotlin" not in t and ".kt" not in t):
                        text.append(t.strip())
                return text
        return []

    skills = {}
    aptitudes = []
    for name, d in srcs[1:]:
        base = d / "data/config/secondInCommand"
        path = base / "SCSkills.csv"
        if path.is_file():
            section = ""
            for r in csv.DictReader(io.StringIO(path.read_text(encoding="utf-8", errors="ignore"))):
                rid = (r.get("id") or "").strip()
                if rid.startswith("#"):
                    section = rid.lstrip("#").strip().lower()
                elif rid:
                    r["_section"] = section
                    skills[rid] = r
        for r in read_csv(base / "SCAptitudes.csv"):
            aptitudes.append((name, r))
    if not aptitudes:
        return []
    for mod, r in aptitudes:
        lines.append(f"### {r.get('name')} (`{r['id']}`, from {mod})")
        prefix = r["id"] + "_"
        for sid, s in skills.items():
            if sid.startswith(prefix) or (s.get("_section") and s["_section"] == (r.get("name") or "").strip().lower()):
                lines.append(f"- **{s.get('name')}**: " + " | ".join(dict.fromkeys(class_text(s.get("plugin")))))
        lines.append("")
    return lines


def clean(t, limit=600):
    t = re.sub(r"\s+", " ", t or "").strip()
    return t[:limit] + ("…" if len(t) > limit else "")


def java_sources(srcs):
    src = {}
    for mod, root in srcs:
        for p in root.glob("data/**/*.java"):
            src[".".join(p.relative_to(root).with_suffix("").parts)] = p.read_text(encoding="utf-8", errors="ignore")
    zf = zipfile.ZipFile(GAME / "starfarer.api.zip")
    for n in zf.namelist():
        if n.endswith(".java") and "/hullmods/" in n:
            src[n[:-5].replace("/", ".")] = zf.read(n).decode("utf-8", "ignore")
    return src


def jar_classes(srcs):
    out = {}
    for mod, root in srcs:
        for jar in root.glob("**/*.jar"):
            try:
                zf = zipfile.ZipFile(jar)
            except Exception:
                continue
            for n in zf.namelist():
                if n.endswith(".class") and "hullmod" in n.lower():
                    out[n[:-6].replace("/", ".")] = (zf, n)
    return out


REASON = re.compile(r"(Incompatible|incompatible|Requires|requires|Cannot|cannot|Can not|can only|Only |Must |must |not compatible|Ship has|Ship does|already)")


def reasons(script, src, classes):
    found = []
    code = src.get(script)
    if code:
        for m in re.finditer(r"getUnapplicableReason\s*\([^)]*\)\s*\{", code):
            body = code[m.end():m.end() + 2500]
            nxt = re.search(r"\n\s*(public|protected|private)\s", body)
            body = body[:nxt.start()] if nxt else body
            found += re.findall(r'"([^"]{6,})"', body)
    elif script in classes:
        zf, n = classes[script]
        for b in re.findall(rb"[\x20-\x7e]{10,}", zf.read(n)):
            t = b.decode()
            if REASON.search(t) and " " in t and "/" not in t and not t.startswith(("L", "(")):
                found.append(re.sub(r"^[^A-Za-z]+", "", t).strip())
    found = [f for f in found if f]
    return list(dict.fromkeys(found))[:8] or None


def constants(script, src):
    code = src.get(script) or ""
    c = re.findall(r"(?:public|private|protected)?\s*static (?:final )?(?:float|int|double) ([A-Z0-9_]+)\s*=\s*([-0-9.f]+)", code)
    return ", ".join(f"{k}={v.rstrip('f')}" for k, v in c[:12]) or None


def hullmods(srcs):
    rows = {hid: (r, r["_mod"]) for hid, r in sscodex.hullmods_db().items()}
    src, classes = java_sources(srcs), jar_classes(srcs)
    live = {}
    lj = sscodex.load_dump("ref-hullmods")
    for h in (lj or {}).get("hullmods", []):
        live[h["id"]] = h
    out = {}
    for hid, (r, mod) in rows.items():
        if not r.get("name") or (r.get("hiddenEverywhere") or "").upper() == "TRUE":
            continue
        lv = live.get(hid) or {}
        tags = r.get("tags") or ""
        name = r["name"] + (" (" + hid + ")" if r["name"] in out else "")
        out[name] = {
            "id": hid,
            "mod": mod,
            "dmod": "dmod" in tags,
            "op": {"frigate": num(r.get("cost_frigate")), "destroyer": num(r.get("cost_dest")),
                   "cruiser": num(r.get("cost_cruiser")), "capital": num(r.get("cost_capital"))},
            "category": r.get("uiTags") or None,
            "tags": tags or None,
            "hiddenFromPlayer": (r.get("hidden") or "").upper() == "TRUE",
            "alwaysUnlocked": (r.get("unlocked") or "").upper() == "TRUE",
            "tier": num(r.get("tier")),
            "description": lv.get("description") or clean(r.get("desc")),
            "sModEffect": lv.get("sModEffect") or clean(r.get("sModDesc")) or None,
            "descriptionFilled": bool(lv.get("description")),
            "constants": None if lv.get("description") else constants(r.get("script"), src),
            "cannotInstallWhen": reasons(r.get("script"), src, classes),
        }
    return out, bool(live)


def fighters(srcs, desc):
    out = {}
    for wid, r in sscodex.wings_db().items():
        w = sscodex.wing_summary(wid)
        if not w or w["hull"] is None or "restricted" in (r.get("tags") or ""):
            continue
        name = w["name"] + " wing" + (" (" + wid + ")" if w["name"] + " wing" in out else "")
        out[name] = {"id": wid, "mod": w["mod"], "role": w["role"], "op": num(w["op"]), "fighters": num(w["num"]),
                     "refitSeconds": num(w["refit"]), "range": num(w["range"]), "hull": num(w["hull"]), "armor": num(w["armor"]),
                     "speed": num(w["speed"]), "shield": w["defense"], "weapons": ", ".join(w["weapons"]) or None,
                     "tier": num(w["tier"]), "tags": r.get("tags") or None, "description": clean(w["about"], 300) or None}
    return out


def simple_csv(srcs, rel, fields, desc_col="desc", key="name", desc=None, dtype=None, filt=None):
    out = {}
    for rid, r in sscodex.merged_csv(rel).items():
        if not r.get(key) or (filt and not filt(r)):
            continue
        d = {"id": rid, "mod": "core" if r["_mod"] == sscodex.VANILLA else r["_mod"]}
        for f, col in fields.items():
            v = r.get(col)
            d[f] = num(v) if num(v) is not None else (v or None)
        text = r.get(desc_col) if desc_col else None
        if desc is not None and dtype:
            text = (desc.get((rid, dtype)) or {}).get("text1") or text
        d["description"] = clean(text) or None
        out[r[key] + (" (" + rid + ")" if r[key] in out else "")] = d
    return out


def item_sources(srcs):
    groups = {}
    for mod, root in srcs:
        path = root / "data/campaign/procgen/drop_groups.csv"
        if not path.is_file():
            continue
        for r in sscodex.read_csv(str(path)):
            item, group, freq = (r.get("commodity") or "").strip(), (r.get("group") or "").strip(), num(r.get("freq"))
            if not item or not group or item.startswith("#") or not freq:
                continue
            groups.setdefault(group, {})[item] = freq
    entities = {}
    for mod, root in srcs:
        for r in read_csv(root / "data/campaign/procgen/salvage_entity_gen_data.csv"):
            for part in re.split(r"[,\n]+", r.get("drop_random") or ""):
                g = part.strip().split(":")[0]
                if g:
                    entities.setdefault(g, set()).add(r["id"])
    names = {}
    for mod, root in srcs:
        for rel in ("data/campaign/commodities.csv", "data/campaign/special_items.csv"):
            for r in read_csv(root / rel):
                if r.get("name"):
                    names[r["id"]] = r["name"]
    out = {}
    for g, items in groups.items():
        total = sum(items.values()) or 1
        for item, f in items.items():
            n = names.get(item, item)
            d = out.setdefault(n, {"id": item, "dropGroups": {}, "salvageFrom": set()})
            d["dropGroups"][g] = f"{round(100 * f / total, 1)}%"
            d["salvageFrom"] |= entities.get(g, set())
    for d in out.values():
        d["salvageFrom"] = ", ".join(sorted(d["salvageFrom"])) or "no salvage entity rolls these groups directly (Tech-Mining, ruins, missions or scripts)"
    return out


def class_strings(srcs, cls):
    rel = cls.replace(".", "/")
    jars = [GAME / "starfarer.api.jar"] + [j for _, root in srcs for j in root.glob("**/*.jar")]
    out = []
    for jar in jars:
        try:
            zf = zipfile.ZipFile(jar)
        except Exception:
            continue
        names = [n for n in zf.namelist() if n == rel + ".class" or n.startswith(rel + "$")]
        for n in names:
            raw = zf.read(n)
            for m in re.finditer(rb"[\x20-\x7e]{30,}", raw):
                t = m.group().decode("ascii", "ignore")
                if " " in t and not t.startswith(("L", "(", "com/", "data/")) and "/" not in t[:12]:
                    out.append(t.strip())
        if names:
            break
    seen = []
    for t in out:
        if t not in seen:
            seen.append(t)
    return seen[:14]


def bar_events(srcs):
    rules = []
    for mod, root in srcs:
        rp = root / "data/campaign/rules.csv"
        if not rp.is_file():
            continue
        rules.extend(sscodex.read_csv(str(rp)))
    rows = {}
    for mod, root in srcs:
        for r in sscodex.read_csv(str(root / "data/campaign/bar_events.csv")) if (root / "data/campaign/bar_events.csv").is_file() else []:
            bid = (r.get("bar event id") or "").strip()
            if not bid or bid.startswith("#"):
                continue
            plugin = (r.get("plugin") or "").strip()
            prompts, options = [], []
            for x in rules:
                trig = (x.get("trigger") or "").strip()
                if trig.startswith(bid + "_blurb") and x.get("text"):
                    prompts.append(clean(x["text"], 300))
                if trig.startswith(bid + "_option") and x.get("options"):
                    options.append(clean(x["options"], 200))
            code = class_strings(srcs, plugin) if plugin else []
            if not prompts:
                prompts = [t for t in code if any(w in t.lower() for w in (" sits ", "you notice", "a man", "a woman", "spacer", "booth", "table", "bar"))][:3]
            rows[bid] = ({"mod": mod, "plugin": plugin.rsplit(".", 1)[-1],
                         "barPrompt": " / ".join(dict.fromkeys(prompts))[:900].replace("|", "/"),
                         "option": " / ".join(dict.fromkeys(options))[:400].replace("|", "/"),
                         "codeText": " | ".join(code)[:900].replace("|", "/")})
    for mod, root in srcs:
        if mod == "core":
            continue
        for jar in root.glob("**/*.jar"):
            try:
                zf = zipfile.ZipFile(jar)
            except Exception:
                continue
            for n in zf.namelist():
                base = n.rsplit("/", 1)[-1]
                if not n.endswith("BarEvent.class") or "$" in base:
                    continue
                cname = base[:-6]
                if cname in rows or any(v.get("plugin") == cname for v in rows.values()):
                    continue
                code = class_strings(srcs, n[:-6].replace("/", "."))
                if not code:
                    continue
                prompts = [t for t in code if any(w in t.lower() for w in (" sits ", "you notice", " man ", " woman ", "spacer", "booth", "table", "examines", "looking"))][:3]
                rows[cname] = {"mod": mod, "plugin": cname, "barPrompt": " / ".join(prompts)[:900].replace("|", "/"),
                               "option": "", "codeText": " / ".join(code)[:900].replace("|", "/")}
    return rows


def write_md(name, title, data, cols):
    lines = [f"# {title}", "", "Generated by tools/gen-reference.py from the game and enabled mods.", "", "| name | " + " | ".join(cols) + " |", "|" + "---|" * (len(cols) + 1)]
    for n in sorted(data):
        d = data[n]
        lines.append("| " + n + " | " + " | ".join("" if d.get(c) is None else (", ".join(f"{k}×{v}" for k, v in d[c].items()) if isinstance(d.get(c), dict) else ", ".join(map(str, d[c])) if isinstance(d.get(c), list) else str(d.get(c))) for c in cols) + " |")
    (OUT / name).write_text("\n".join(lines) + "\n", encoding="utf-8")


def mod_id(d):
    info = d / "mod_info.json"
    m = re.search(r'"id"\s*:\s*"([^"]+)"', info.read_text(encoding="utf-8", errors="ignore")) if info.is_file() else None
    return m.group(1) if m else None


COVERED = {
    "nexerelin": "state.nexerelin, state.groundBattle, intel (alliances, agents, invasions, commission)",
    "aotd_vok": "world.aotdResearch, colonies[].aotdDevelopmentPlan, world.aotdDevelopmentPlans, colonies[].synergies, build menus know the research",
    "aotd_sop": "world.aotdSeatsOfPower (policies, monopolies, goals)",
    "aotd_theory_of_toolbox": "colonies[].totCommodities, world.aotdEconomy (commodities, productionLines, contracts), state.systemStructures",
    "IndEvo": "colonies[].ruinedInfra, location.indevoDefenses, exploration objects",
    "Terraforming & Station Construction": "colonies[].terraforming, state.buildInSystem, state.stationConstruction",
    "second_in_command": "player skill tree and executive officers",
    "sun_starship_legends": "fleet[].legend (tier, traits, loyalty)",
    "shipmasterysystem": "world.shipMastery, dmodRestoration discounts",
    "assortment_of_things": "world.ratArtifacts, ratFrontiersAndExotech",
    "secretsofthefrontier": "world.modState.secretsOfTheFrontier, exploration objects",
    "swp": "world.swpFamousBounties",
    "underworld": "world.modState.underworld",
    "timid_commissioned_hull_mods": "world.modState.commissionedCrews",
    "Cryo_but_better": "world.modState.dreamsOfPast",
}


def mods_overview(srcs, topics):
    loaded = sscodex.load_json(os.path.join(sscodex.COMMON, "claude_loaded_mods.json.data")) or {}
    game_version = str(loaded.get("gameVersion") or "")
    enabled_ids = {mod_id(d) for _, d in srcs[1:]}
    rows, lines = [], ["# Installed mods", "",
                       "Generated by tools/gen-reference.py: every enabled mod, whether it fits this game version, missing",
                       "dependencies, what it adds (rows it contributes to the other reference files) and whether the dumps have",
                       "a section for it. A mod without a section is still covered by the generic data: its ships, weapons,",
                       "hullmods, industries, intel, missions and memory flags. mod_briefs.md (if present) says what each mod changes.", ""]
    if game_version:
        lines.append(f"Game version: {game_version}")
        lines.append("")
    for name, d in srcs[1:]:
        info = sscodex.loose_json(str(d / "mod_info.json")) or {}
        mid = str(info.get("id") or d.name)
        want = str(info.get("gameVersion") or "")
        deps = [x.get("id") if isinstance(x, dict) else str(x) for x in info.get("dependencies") or []]
        missing = [x for x in deps if x and x not in enabled_ids]
        adds = {t: sum(1 for r in (data.values() if isinstance(data, dict) else data)
                       if isinstance(r, dict) and r.get("mod") == name) for t, (data, _, _) in topics.items()}
        adds = {t: n for t, n in adds.items() if n}
        ver = info.get("version")
        ver = ".".join(str(ver.get(k, 0)) for k in ("major", "minor", "patch")) if isinstance(ver, dict) else str(ver or "?")
        row = {"id": mid, "name": name, "version": ver,
               "folder": d.name, "gameVersion": want, "utility": bool(info.get("utility")) and str(info.get("utility")).lower() != "false",
               "missingDependencies": missing, "adds": adds, "dumpSection": COVERED.get(mid, "")}
        gv, mv = re.search(r"\d+\.\d+", game_version or ""), re.search(r"\d+\.\d+", want)
        if gv and mv:
            row["fitsGame"] = gv.group(0) == mv.group(0)
        rows.append(row)
        flags = []
        if missing:
            flags.append("MISSING DEPENDENCIES: " + ", ".join(missing))
        if row.get("fitsGame") is False:
            flags.append(f"made for {want}, game is {game_version}")
        what = ", ".join(f"{n} {t}" for t, n in adds.items()) or "no ships, weapons or colony content (scripts, rules or UI)"
        lines.append(f"- **{name.strip()}** `{mid}` {row['version']} (for {want or '?'}){' — ' + '; '.join(flags) if flags else ''}")
        lines.append(f"  adds: {what}")
        lines.append(f"  in the dumps: {row['dumpSection'] or 'generic data only'}")
    disabled = []
    for info_path in sorted((Path(sscodex.GAME) / "mods").glob("*/mod_info.json")):
        folder = info_path.parent.name
        info = sscodex.loose_json(str(info_path)) or {}
        if info.get("id") and info.get("id") not in enabled_ids:
            disabled.append(f"{info.get('name') or folder} ({folder})")
    if disabled:
        lines += ["", "Installed but not enabled: " + "; ".join(disabled)]
    (OUT / "mods.json").write_text(json.dumps(rows, ensure_ascii=False, indent=0), encoding="utf-8")
    (OUT / "mods.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return len(rows)


def mod_settings(srcs):
    lines = ["# Mod settings (LunaLib)", "",
             "Generated by tools/gen-reference.py: every LunaLib setting of the enabled mods with the value this game uses",
             "(saves/common/LunaSettings, else the default). \"(default X)\" marks a value the player changed. Use it to",
             "know which optional mod features are switched on and their numbers (ranges, chances, costs, cooldowns).", ""]
    count = 0
    for name, d in srcs[1:]:
        csv_path = d / "data/config/LunaSettings.csv"
        if not csv_path.is_file():
            continue
        mid = mod_id(d)
        saved = {}
        sp = Path(sscodex.COMMON) / "LunaSettings" / f"{mid}.json.data"
        if sp.is_file():
            saved = sscodex.loose_json(str(sp)) or {}
        rows = sscodex.read_csv(str(csv_path))
        lines += [f"## {name} ({mid})", ""]
        tab = None
        for r in rows:
            fid = (r.get("fieldID") or "").strip()
            ftype = (r.get("fieldType") or "").strip()
            if not fid or fid.startswith("#"):
                continue
            if ftype in ("Header", "Text"):
                head = (r.get("defaultValue") or r.get("fieldName") or "").strip()
                if ftype == "Header" and head:
                    lines.append(f"### {head}")
                continue
            if (r.get("tab") or "") != tab:
                tab = r.get("tab") or ""
                if tab:
                    lines.append(f"#### tab: {tab}")
            default = (r.get("defaultValue") or "").strip()
            value = saved.get(fid, default)
            vs = json.dumps(value, ensure_ascii=False) if not isinstance(value, str) else value
            changed = fid in saved and str(saved[fid]).lower().rstrip("0").rstrip(".") != default.lower().rstrip("0").rstrip(".")
            desc = clean((r.get("fieldDescription") or "").replace("%%", "%"), 400)
            lines.append(f"- {r.get('fieldName') or fid} = {vs}" + (f" (default {default})" if changed else "") + (f": {desc}" if desc else ""))
            count += 1
        lines.append("")
    (OUT / "mod_settings.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return count


QUEST_SRC_PAT = re.compile(r"(mission|quest|intel|rulecmd|dialog|event|story|encounter|bar|plugins/|combat/special)", re.I)


def quests(srcs):
    import shutil
    qdir = OUT / "quests"
    if qdir.exists():
        shutil.rmtree(qdir)
    (qdir / "src").mkdir(parents=True)
    index = ["# Quests and missions", "",
             "rules-<mod>.txt: every dialog rule of the game and each enabled mod, one block per rule:",
             "id | trigger | conditions | script | options, then the text the game shows. Rules of one quest share a",
             "prefix (e.g. gaFC = Finding Coureuse, gaProbe = Recover Instrument Package, MemoryAthena = Sierra's A Memory).",
             "src/<mod>/...: Java sources of missions, intel, dialogs and rule commands (stages, variations, spawn",
             "locations, battle setup). Below: mission classes with their global reference flag (= rule prefix).", ""]
    refs = []

    def add_src(mod, rel, text):
        dst = qdir / "src" / mod / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_text(text, encoding="utf-8")
        found = False
        for m in re.finditer(r'setGlobalReference\("\$([A-Za-z0-9]+)_ref"', text):
            refs.append((mod, Path(rel).stem, m.group(1), f"src/{mod}/{rel}"))
            found = True
        if not found and mod != "core" and Path(rel).stem.endswith("Intel"):
            refs.append((mod, Path(rel).stem, "-", f"src/{mod}/{rel}"))

    for name, d in srcs:
        slug = re.sub(r"[^A-Za-z0-9]+", "-", name).strip("-").lower() or "mod"
        rules = d / "data/campaign/rules.csv"
        if rules.is_file():
            out = []
            text = rules.read_text(encoding="utf-8", errors="ignore")
            for r in csv.reader(io.StringIO(text)):
                if len(r) < 2 or not r[0].strip() or r[0].startswith("#") or r[0] == "id":
                    continue
                f = [(x or "").replace("\r", "").strip().replace("\n", " ; ") for x in (r + [""] * 6)[:6]]
                out.append(f"{f[0]} | {f[1]} | {f[2]} | {f[3]} | {f[5]}\n    {f[4][:700]}")
            if out:
                (qdir / f"rules-{slug}.txt").write_text("\n".join(out) + "\n", encoding="utf-8")
                index.append(f"- rules-{slug}.txt: {len(out)} rules from {name}")
        if name == "core":
            zf = zipfile.ZipFile(GAME / "starfarer.api.zip")
            for n in zf.namelist():
                if n.endswith(".java") and ("/campaign/missions/" in n or "/campaign/intel/misc/" in n or "/rulecmd/" in n):
                    add_src("core", n.split("com/fs/starfarer/api/impl/campaign/", 1)[-1], zf.read(n).decode("utf-8", "ignore"))
            continue
        for sd in (d / "src", d / "jars/src"):
            if not sd.is_dir():
                continue
            for f in sd.rglob("*"):
                if f.suffix in (".java", ".kt") and QUEST_SRC_PAT.search(str(f.relative_to(sd))):
                    add_src(slug, str(f.relative_to(sd)), f.read_text(encoding="utf-8", errors="ignore"))
    index += ["", "## Mission classes (intel type = class name; prefix = rules prefix and $<prefix>_* flags)", ""]
    for mod, cls, pref, path in sorted(refs):
        index.append(f"- {cls} ({mod}): prefix {pref}, {path}")
    (qdir / "INDEX.md").write_text("\n".join(index) + "\n", encoding="utf-8")
    return len(refs)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    srcs = sources()
    w = weapons(srcs)
    h = hulls(srcs)
    (OUT / "weapons.json").write_text(json.dumps(w, ensure_ascii=False, indent=0), encoding="utf-8")
    (OUT / "hulls.json").write_text(json.dumps(h, ensure_ascii=False, indent=0), encoding="utf-8")
    write_md("weapons.md", "Weapons (dps from the game's formulas; damagePerHit is one projectile, a MIRV submunition or dps/2 for beams; armorDpsVs1000 includes damage type and armor reduction)", w,
             ["size", "slot", "op", "damageType", "kind", "damagePerHit", "dps", "sustainedDps", "fluxPerDamage", "range", "armorDpsVs1000", "role", "notes", "mod"])
    write_md("hulls.md", "Hulls (skins resolved over their base hull; module = a part of a station or multi-section ship, not a ship of its own)", h, ["size", "designation", "dp", "suppliesPerMonth", "cargo", "fuel", "minCrew", "maxCrew", "op", "speed", "fighterBays", "hull", "armor", "flux", "dissipation", "defense", "system", "slots", "builtInMods", "builtIn", "baseValue", "skinOf", "module", "mod"])
    sk = ["# Skills", "", "Generated by tools/gen-reference.py. Numbers are the skill classes' constants.", ""] + vanilla_skills() + sic_skills(srcs)
    (OUT / "skills.md").write_text("\n".join(sk) + "\n", encoding="utf-8")
    desc = sscodex.descriptions()
    hm, filled = hullmods(srcs)
    topics = {
        "hullmods": (hm, "Hullmods: OP cost per hull size, effect text, s-mod bonus, when it cannot be installed",
                     ["op", "category", "description", "sModEffect", "constants", "cannotInstallWhen", "dmod", "mod"]),
        "fighters": (fighters(srcs, desc), "Fighter and bomber wings",
                     ["role", "op", "fighters", "refitSeconds", "range", "hull", "armor", "speed", "shield", "weapons", "description", "mod"]),
        "shipsystems": (simple_csv(srcs, "data/shipsystems/ship_systems.csv",
                                   {"fluxPerUse": "flux/use", "fluxPerSecond": "flux/second", "maxUses": "max uses", "regen": "regen",
                                    "active": "active", "cooldown": "cooldown", "toggle": "toggle", "tags": "tags"},
                                   desc_col=None, desc=desc, dtype="SHIP_SYSTEM"), "Ship systems",
                        ["fluxPerUse", "fluxPerSecond", "maxUses", "regen", "active", "cooldown", "toggle", "description", "mod"]),
        "commodities": (simple_csv(srcs, "data/campaign/commodities.csv",
                                   {"basePrice": "base price", "tags": "tags", "demandClass": "demand class"}, desc=desc, dtype="RESOURCE"),
                        "Commodities (illegal ones are tagged; legality also depends on the faction)",
                        ["basePrice", "tags", "description", "mod"]),
        "industries": (simple_csv(srcs, "data/campaign/industries.csv",
                                  {"costMult": "cost mult", "buildDays": "build time", "income": "income", "upkeep": "upkeep",
                                   "upgrade": "upgrade", "downgrade": "downgrade", "tags": "tags"}),
                       "Colony industries and structures", ["buildDays", "costMult", "upkeep", "upgrade", "tags", "description", "mod"]),
        "special_items": (simple_csv(srcs, "data/campaign/special_items.csv",
                                     {"basePrice": "base price", "tags": "tags", "params": "plugin params"}),
                          "Special items (colony items, cores, blueprints packages); params name the industry they fit",
                          ["basePrice", "params", "tags", "description", "mod"]),
        "conditions": (simple_csv(srcs, "data/campaign/market_conditions.csv", {"tags": "tags"}),
                       "Planet and market conditions", ["tags", "description", "mod"]),
        "abilities": (simple_csv(srcs, "data/campaign/abilities.csv", {"type": "type", "tags": "tags"}),
                      "Campaign abilities", ["type", "description", "mod"]),
    }
    topics["bar_events"] = (bar_events(srcs), "Bar events: id as in state.missionOffers.bar[].event, the visitor line the bar shows (to match a visitor to an event), the option and text from the event code",
                            ["mod", "plugin", "barPrompt", "option", "codeText"])
    topics["item_sources"] = (item_sources(srcs), "Where items drop: share within each salvage drop group and the salvage entities that roll that group",
                               ["dropGroups", "salvageFrom"])
    for t, (data, title, cols) in topics.items():
        (OUT / f"{t}.json").write_text(json.dumps(data, ensure_ascii=False, indent=0), encoding="utf-8")
        write_md(f"{t}.md", title, data, cols)
    index = ["# Reference index", "", "Generated by tools/gen-reference.py from the game and its enabled mods.",
             "Each topic has a .md table (grep by name) and a .json with the same rows.", "",
             "- weapons.md: weapons, size, slot type, OP, damage per hit, dps and sustained dps, flux per damage, range, damage to 1000 armor, role and notes (MIRV, mines, unguided)",
             "- hulls.md: ship hulls incl. skins (Legion (XIV), Buffalo (P)...), DP, supplies per month, cargo, fuel, min/max crew, OP, speed, fighter bays, hull, armor, flux, shield/phase, system, weapon slots, built-ins",
             "- skills.md: player, officer and Second-in-Command skills with their numbers",
             "- crises.md: colony crises (hostile activity): what feeds each, how to slow, defuse, remove or speed it up",
             "- bounties.md: when and how bounties pay (relations, docking, involvement)",
             "- command_tabs.md: the Command tab (Domain/Income/Faction/Military/Research/Terraforming), the Theory of Toolbox economy, trade contracts and Spaceframe Modules"]
    index.append(f"- mod_settings.md: LunaLib settings of every enabled mod with the values in use ({mod_settings(srcs)} settings): which optional mod features are on")
    for t, (data, title, cols) in topics.items():
        index.append(f"- {t}.md: {title} ({len(data)} rows)")
    nm = mods_overview(srcs, dict(topics, weapons=(w, "", []), hulls=(h, "", [])))
    index.append(f"- mods.md: the {nm} enabled mods: game version fit, missing dependencies, what each adds, which dump sections cover it")
    if (OUT / "mod_briefs.md").is_file():
        index.append("- mod_briefs.md: what each mod changes in play and what to keep in mind when advising (written once per mod version by the advisor)")
    nq = quests(srcs)
    index.append(f"- quests/INDEX.md: quest and mission mechanics: dialog rules of the game and mods (quests/rules-*.txt) and mission sources (quests/src), {nq} mission classes indexed")
    (OUT / "INDEX.md").write_text("\n".join(index) + "\n", encoding="utf-8")
    print(f"weapons {len(w)}, hulls {len(h)}, " + ", ".join(f"{t} {len(v[0])}" for t, v in topics.items())
          + f", mods {len(srcs) - 1}, hullmod texts from game: {filled}")


if __name__ == "__main__":
    main()
