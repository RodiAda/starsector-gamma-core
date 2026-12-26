"""Shared Starsector data layer for ss-codex, ss-state, ss-advisor and gen-reference.

One place for: enabled mods in game load order, merged game data (rules from TriOS, checked there
against the decompiled game), State Dump files, what the player owns and what each faction knows."""
import csv, glob, json, os, re, time

def _find_root():
    if os.environ.get("SS_GAME"):
        return os.environ["SS_GAME"]
    if os.environ.get("SS_COMMON"):
        return os.path.dirname(os.path.dirname(os.path.abspath(os.environ["SS_COMMON"])))
    for cand in ("~/Games/starsector", "~/Games/Starsector", "C:/Program Files (x86)/Fractal Softworks/Starsector",
                 "C:/Program Files/Fractal Softworks/Starsector", "/Applications/Starsector.app"):
        cand = os.path.expanduser(cand)
        if os.path.isdir(os.path.join(cand, "mods")):
            return cand
    return os.path.expanduser("~/Games/starsector")


def _find_core(root):
    """Where the game's own data/ and starfarer.api.zip live: the root on Linux, starsector-core on Windows, inside the app bundle on macOS."""
    if os.environ.get("SS_CORE"):
        return os.environ["SS_CORE"]
    for sub in ("", "starsector-core", "Contents/Resources/Java", "Starsector.app/Contents/Resources/Java"):
        p = os.path.join(root, sub)
        if os.path.isfile(os.path.join(p, "starfarer.api.zip")) or os.path.isdir(os.path.join(p, "data", "hulls")):
            return os.path.normpath(p)
    return root


GAME = _find_root()
CORE = _find_core(GAME)
COMMON = os.environ.get("SS_COMMON") or os.path.join(GAME, "saves", "common")
GAME_LOG = next((p for p in (os.path.join(CORE, "starsector.log"), os.path.join(GAME, "starsector.log")) if os.path.isfile(p)),
                os.path.join(CORE, "starsector.log"))
ARMOR_MULT = {"HIGH_EXPLOSIVE": 2.0, "KINETIC": 0.5, "FRAGMENTATION": 0.25, "ENERGY": 1.0}
SHIELD_MULT = {"HIGH_EXPLOSIVE": 0.5, "KINETIC": 2.0, "FRAGMENTATION": 0.25, "ENERGY": 1.0}
SHORT = {"HIGH_EXPLOSIVE": "HE", "KINETIC": "KIN", "FRAGMENTATION": "FRAG", "ENERGY": "EN"}
PROJ_FOLDERS = ("data/weapons", "data/shipsystems/proj")
HIDDEN_SLOTS = {"BUILT_IN", "DECORATIVE", "SYSTEM", "STATION_MODULE", "LAUNCH_BAY"}


class Loose:
    def __init__(self, s):
        self.s, self.i = s, 0

    def ws(self):
        s = self.s
        while self.i < len(s):
            c = s[self.i]
            if c in " \t\r\n,":
                self.i += 1
            elif c == "#" or s.startswith("//", self.i):
                n = s.find("\n", self.i)
                self.i = len(s) if n < 0 else n
            elif s.startswith("/*", self.i):
                n = s.find("*/", self.i + 2)
                self.i = len(s) if n < 0 else n + 2
            else:
                break

    def value(self):
        self.ws()
        c = self.s[self.i]
        if c == "{":
            self.i += 1
            out = {}
            while True:
                self.ws()
                if self.s[self.i] == "}":
                    self.i += 1
                    return out
                k = self.scalar(key=True)
                self.ws()
                if self.s[self.i] in ":=":
                    self.i += 1
                out[str(k)] = self.value()
        if c == "[":
            self.i += 1
            out = []
            while True:
                self.ws()
                if self.s[self.i] == "]":
                    self.i += 1
                    return out
                out.append(self.value())
        return self.scalar()

    def scalar(self, key=False):
        s = self.s
        c = s[self.i]
        if c in "\"'":
            j, buf = self.i + 1, []
            while s[j] != c:
                if s[j] == "\\":
                    j += 1
                    buf.append({"n": "\n", "t": "\t"}.get(s[j], s[j]))
                else:
                    buf.append(s[j])
                j += 1
            self.i = j + 1
            return "".join(buf)
        m = re.compile(r"[^:=\n]*" if key else r"[^,:=\]\}\n#]*").match(s, self.i)
        tok = m.group(0).strip()
        self.i = m.end()
        if key:
            return tok
        low = tok.lower()
        if low in ("true", "false"):
            return low == "true"
        if low == "null":
            return None
        if re.fullmatch(r"[-+]?(\d+\.?\d*|\.\d+)(e[-+]?\d+)?[fFdD]?", tok):
            return float(tok.rstrip("fFdD"))
        return tok

def loose_json(path):
    try:
        return Loose(open(path, encoding="utf-8", errors="ignore").read()).value()
    except (IndexError, AttributeError, RecursionError):
        return None

def num(x):
    if isinstance(x, bool):
        return None
    if isinstance(x, (int, float)):
        return float(x)
    try:
        return float(str(x).strip().rstrip("fF"))
    except (TypeError, ValueError):
        return None

def strlist(x):
    if isinstance(x, list):
        return [str(v) for v in x]
    if isinstance(x, str):
        return [v.strip() for v in x.split(",") if v.strip()]
    return []

def fmt(x, nd=0):
    return "-" if x is None else f"{x:.{nd}f}"



VANILLA = "vanilla"
_CACHE = {}


def cached(key, fn):
    if key not in _CACHE:
        _CACHE[key] = fn()
    return _CACHE[key]


def _version_key(v):
    if isinstance(v, dict):
        v = ".".join(str(v.get(k, 0)) for k in ("major", "minor", "patch"))
    return [int(x) if x.isdigit() else x for x in re.findall(r"\d+|[a-z]+", str(v or "").lower())]


def _loaded_dirs():
    loaded = os.path.join(COMMON, "claude_loaded_mods.json.data")
    if os.path.isfile(loaded):
        try:
            with open(loaded, encoding="utf-8") as f:
                return {os.path.basename(str(m.get("path", "")).replace("\\", "/").rstrip("/")) for m in json.load(f).get("mods", [])}
        except (OSError, ValueError):
            pass
    if not os.path.isfile(GAME_LOG):
        return set()
    text = open(GAME_LOG, encoding="utf-8", errors="ignore").read()
    return set(m.group(1) for m in re.finditer(r"[/\\]mods[/\\]([^/\\\]\n]+?)(?:\]| \(|[/\\])", text))


def mod_list():
    """Enabled mods in game load order: (dir, name, id). Several folders with one id: the one the log shows loaded, else the newest version."""
    def build():
        enabled = set((loose_json(os.path.join(GAME, "mods/enabled_mods.json")) or {}).get("enabledMods", []))
        loaded = _loaded_dirs()
        by_id = {}
        for info in sorted(glob.glob(os.path.join(GAME, "mods/*/mod_info.json"))):
            mi = loose_json(info) or {}
            mid = mi.get("id")
            if mid not in enabled:
                continue
            d = os.path.dirname(info)
            by_id.setdefault(mid, []).append((os.path.basename(d) in loaded, _version_key(mi.get("version")), d, mi))
        mods = []
        for mid, cands in by_id.items():
            cands.sort(key=lambda c: (c[0], c[1]))
            _, _, d, mi = cands[-1]
            mods.append((str(mi.get("sortString") or mi.get("name") or mid), mid, d, str(mi.get("name") or mid)))
        mods.sort(key=lambda t: (t[0], t[1]))
        return [(d, name, mid) for _, mid, d, name in mods]
    return cached("mods", build)


def sources():
    """Priority order: mods first (first wins for spreadsheets), the game core last."""
    return [(d, name) for d, name, _ in mod_list()] + [(CORE, VANILLA)]


def override_order():
    """For loops where a later source overwrites an earlier one: core first, the highest-priority mod last."""
    return [(CORE, VANILLA)] + [(d, name) for d, name, _ in reversed(mod_list())]


DUMPS = {"state": "claude_state.json", "world": "claude_world.json", "events": "claude_events.json", "mark": "claude_mark.json",
         "catalog": "claude_catalog.json", "combat": "claude_combat.json",
         "omni-markets": "claude_omni_markets.json", "omni-battle": "claude_omni_battle.json", "omni-combat": "claude_omni_combat.json",
         "ref-hullmods": "claude_ref_hullmods.json", "ref-skills": "claude_ref_skills.json", "diag": "claude_diag.json"}


def _read_dump_file(path, tries=4):
    for i in range(tries):
        try:
            with open(path, encoding="utf-8") as f:
                return json.load(f)
        except ValueError:
            if i == tries - 1:
                raise
            time.sleep(0.15)


def load_json(path):
    """A State Dump file with its split parts (name_part_<key>) and market shards (name_part<N>) put back.
    The game may be rewriting a file while it is read: a torn read is retried, and a part that stays
    unreadable is listed in "unavailableParts" instead of silently vanishing."""
    try:
        data = _read_dump_file(path)
    except (OSError, ValueError):
        return None
    folder, fname = os.path.split(path)
    base = fname.split(".json")[0]
    suffix = fname[fname.index(".json") + 5:] if ".json" in fname else ""
    if isinstance(data, dict) and isinstance(data.get("parts"), list):
        for key in data.pop("parts"):
            safe = "".join(ch for ch in key if ch.isalnum())
            try:
                data[key] = _read_dump_file(os.path.join(folder, f"{base}_part_{safe}.json{suffix}"))
            except (OSError, ValueError) as e:
                data.setdefault("unavailableParts", {})[key] = "file missing" if isinstance(e, OSError) else "the game was writing it, read again"
    if isinstance(data, dict) and isinstance(data.get("eventsArchive"), list):
        data["events"] = data.pop("eventsArchive") + (data.get("events") or [])
        data.pop("eventsNote", None)
    if isinstance(data, dict) and isinstance(data.get("colonyPlans"), dict):
        plans = data.pop("colonyPlans")
        for col in data.get("colonies") or []:
            if isinstance(col, dict) and isinstance(plans.get(col.get("name")), dict):
                col.update(plans[col["name"]])
    if isinstance(data, dict) and data.get("shards"):
        for i in range(1, int(data["shards"]) + 1):
            try:
                data["markets"].update(_read_dump_file(os.path.join(folder, f"{base}_part{i}.json{suffix}"))["markets"])
            except (OSError, ValueError, KeyError):
                pass
    return data


def dump_path(name):
    for suffix in (".data", ""):
        p = os.path.join(COMMON, DUMPS[name] + suffix)
        if os.path.exists(p):
            return p
    return None


def load_dump(name):
    p = dump_path(name)
    return load_json(p) if p else None


def industries_db():
    return cached("industries", lambda: merged_csv("data/campaign/industries.csv"))


def ship_name(hid):
    h = ships_db().get(hid)
    return str(h["row"].get("name") or h["file"].get("hullName") or hid) if h else hid


def faction_knowledge(world=None):
    world = load_dump("world") if world is None else world
    return (world or {}).get("factionKnowledge") or {}


def player_blueprints(world=None):
    """What the player faction can build, by name, from the live factionKnowledge section."""
    fk = faction_knowledge(world)
    me = (fk.get("factions") or {}).get(fk.get("playerFaction", "player"))
    if not me:
        return None
    ships = ships_db()
    return {
        "ships": sorted(f"{ship_name(i)} ({str(ships[i]['file'].get('hullSize', '?')).lower()})" if i in ships else i for i in me.get("ships", [])),
        "weapons": sorted(weapon_name(i) for i in me.get("weapons", [])),
        "fighters": sorted(wing_name(i) + " Wing" for i in me.get("fighters", [])),
        "hullmods": sorted({hullmod_name(i) for i in me.get("hullmods", [])}
                           | {r.get("name", i) for i, r in hullmods_db().items()
                              if str(r.get("unlocked", "")).upper() == "TRUE" and str(r.get("hiddenEverywhere", "")).upper() != "TRUE"}),
        "industries": sorted(str((industries_db().get(i) or {}).get("name", i)) for i in me.get("industries", [])),
    }


def wing_summary(wid):
    r = wings_db().get(wid)
    if not r:
        return None
    v = variants_db().get(r.get("variant", "")) or {}
    hid = str(v.get("hullId", ""))
    h = ships_db().get(hid)
    hr = h["row"] if h else {}
    weapons = []
    for g in v.get("weaponGroups") or []:
        weapons += [weapon_name(w) for w in (g.get("weapons") or {}).values()]
    weapons += [weapon_name(w) for w in ((h or {}).get("file", {}).get("builtInWeapons") or {}).values()]
    return {
        "id": wid, "name": wing_name(wid), "mod": r["_mod"], "role": r.get("role desc") or r.get("role"), "op": num(r.get("op cost")),
        "num": num(r.get("num")), "refit": num(r.get("refit")), "range": num(r.get("range")), "tier": num(r.get("tier")),
        "tags": strlist(r.get("tags")), "hull": num(hr.get("hitpoints")), "armor": num(hr.get("armor rating")),
        "speed": num(hr.get("max speed")), "defense": hr.get("shield type") or None,
        "weapons": list(dict.fromkeys(weapons)), "about": first_sentence(desc_text(hid, "SHIP"), 300),
    }


def hullmod_summary(mid):
    r = hullmods_db().get(mid)
    if not r:
        return None
    return {"id": mid, "name": r.get("name", mid), "mod": r["_mod"], "tags": strlist(r.get("tags")), "uiTags": strlist(r.get("uiTags")),
            "cost": dict(zip(("frigate", "destroyer", "cruiser", "capital"),
                             [num(r.get(c)) for c in ("cost_frigate", "cost_dest", "cost_cruiser", "cost_capital")])),
            "hidden": str(r.get("hidden", "")).upper() == "TRUE", "hiddenEverywhere": str(r.get("hiddenEverywhere", "")).upper() == "TRUE",
            "alwaysUnlocked": str(r.get("unlocked", "")).upper() == "TRUE", "tier": num(r.get("tier")), "script": r.get("script"),
            "short": re.sub(r"\s+", " ", r.get("short", "")).strip(), "desc": re.sub(r"\s+", " ", r.get("desc", "")).strip(),
            "sModDesc": re.sub(r"\s+", " ", r.get("sModDesc", "")).strip()}


def read_csv(path):
    with open(path, encoding="utf-8-sig", errors="ignore") as f:
        rows = list(csv.reader(f))
    if not rows:
        return []
    head = [h.strip() for h in rows[0]]
    return [dict(zip(head, r)) for r in rows[1:] if r and any(x.strip() for x in r) and not r[0].lstrip().startswith("#")]

def merged_csv(rel, key="id", keep=None):
    out = {}
    for root, name in sources():
        p = os.path.join(root, rel)
        if os.path.exists(p):
            for r in read_csv(p):
                k = r.get(key, "").strip() if isinstance(key, str) else key(r)
                if k and (keep is None or keep(r)):
                    out.setdefault(k, dict(r, _mod=name))
    return out

def deep_merge(base, over):
    if isinstance(base, dict) and isinstance(over, dict):
        out = dict(base)
        for k, v in over.items():
            out[k] = deep_merge(out[k], v) if k in out else v
        return out
    if isinstance(base, list) and isinstance(over, list):
        if over and over[0] == "core_clearArray":
            return over[1:]
        return base + over
    return over

def merged_json(folder, pattern, ignore=None):
    src = sources()
    by_path, owner = {}, {}
    for root, name in [src[-1]] + src[:-1]:
        base = os.path.join(root, folder)
        for f in sorted(glob.glob(os.path.join(base, "**", pattern), recursive=True)):
            rel = os.path.relpath(f, base)
            if ignore and ignore(rel):
                continue
            data = loose_json(f)
            if isinstance(data, dict):
                by_path[rel] = deep_merge(by_path[rel], data) if rel in by_path else data
                owner[rel] = name
    return by_path, owner



def descriptions():
    def build():
        out = {}
        for root, _ in sources():
            p = os.path.join(root, "data/strings/descriptions.csv")
            if os.path.exists(p):
                for r in read_csv(p):
                    out.setdefault((r.get("id", ""), r.get("type", "")), r)
        return out
    return cached("desc", build)

def desc_text(i, t, field="text1"):
    return (descriptions().get((i, t)) or {}).get(field, "") or ""

def first_sentence(s, n=200):
    s = re.sub(r"\s+", " ", s or "").strip()
    return re.split(r"(?<=[.!?])\s", s)[0][:n]

def weapons_db():
    def build():
        rows = merged_csv("data/weapons/weapon_data.csv")
        wpn_by_path, _ = merged_json("data/weapons", "*.wpn")
        wpn = {}
        for data in wpn_by_path.values():
            if data.get("id"):
                wpn.setdefault(str(data["id"]), data)
        proj = {}
        for folder in PROJ_FOLDERS:
            by_path, _ = merged_json(folder, "*.proj")
            for data in by_path.values():
                if str(data.get("specClass", "")).lower() == "missile" and data.get("id"):
                    proj.setdefault(str(data["id"]), data)
        return rows, wpn, proj
    return cached("weapons", build)

def ships_db():
    def build():
        rows = merged_csv("data/hulls/ship_data.csv")
        ship_by_path, _ = merged_json("data/hulls", "*.ship")
        ship_files = {}
        for data in ship_by_path.values():
            if data.get("hullId"):
                ship_files.setdefault(str(data["hullId"]), data)
        hulls = {}
        for hid, r in rows.items():
            hulls[hid] = {"row": r, "file": ship_files.get(hid, {}), "skin": None, "base": hid}
        skins, _ = merged_json("data/hulls/skins", "*.skin")
        pending = [s for s in skins.values() if s.get("skinHullId") and s.get("baseHullId")]
        while pending:
            left = []
            for s in pending:
                base = hulls.get(str(s["baseHullId"]))
                if base is None:
                    left.append(s)
                    continue
                hulls[str(s["skinHullId"])] = resolve_skin(base, s)
            if len(left) == len(pending):
                break
            pending = left
        return hulls
    return cached("ships", build)

def resolve_skin(base, s):
    row = dict(base["row"])
    f = json.loads(json.dumps(base["file"]))
    mods = [m for m in strlist(f.get("builtInMods")) if m not in strlist(s.get("removeBuiltInMods"))]
    mods += [m for m in strlist(s.get("builtInMods")) if m not in mods]
    f["builtInMods"] = mods
    bw = dict(f.get("builtInWeapons") or {})
    for k in strlist(s.get("removeBuiltInWeapons")):
        bw.pop(k, None)
    bw.update(s.get("builtInWeapons") or {})
    f["builtInWeapons"] = bw
    slots = [sl for sl in (f.get("weaponSlots") or []) if sl.get("id") not in strlist(s.get("removeWeaponSlots"))]
    changes = s.get("weaponSlotChanges") or {}
    f["weaponSlots"] = [dict(sl, **{k: v for k, v in (changes.get(sl.get("id")) or {}).items() if k in ("angle", "arc", "mount", "size", "type")}) for sl in slots]
    if s.get("builtInWings") is not None:
        f["builtInWings"] = s["builtInWings"]
    hints = [h for h in strlist(row.get("hints")) if h not in strlist(s.get("removeHints"))]
    hints += [h for h in strlist(s.get("addHints")) if h not in hints]
    row["hints"] = ", ".join(hints)
    if s.get("tags") is not None:
        row["tags"] = ", ".join(strlist(s["tags"]))
    for key, col in (("hullName", "name"), ("hullDesignation", "designation"), ("systemId", "system id"),
                     ("ordnancePoints", "ordnance points"), ("fighterBays", "fighter bays"), ("maxSpeed", "max speed"),
                     ("shieldEfficiency", "shield efficiency"), ("suppliesToRecover", "supplies/rec"), ("suppliesPerMonth", "supplies/mo")):
        if s.get(key) is not None:
            row[col] = s[key]
    if s.get("manufacturer") or s.get("tech"):
        row["tech/manufacturer"] = s.get("manufacturer") or s.get("tech")
    fp = num(s.get("fleetPoints")) if s.get("fleetPoints") is not None else num(row.get("fleet pts"))
    if fp is not None and s.get("fpMod") is not None:
        fp += num(s["fpMod"]) or 0
    row["fleet pts"] = fp
    bv = num(s.get("baseValue")) if s.get("baseValue") is not None else num(row.get("base value"))
    if bv is not None and s.get("baseValueMult") is not None:
        bv *= num(s["baseValueMult"]) or 1
    row["base value"] = bv
    row["id"] = s["skinHullId"]
    row["_mod"] = base["row"].get("_mod")
    return {"row": row, "file": f, "skin": s, "base": base["base"]}

def variants_db():
    def build():
        by_path, _ = merged_json("data/variants", "*.variant")
        out = {}
        for v in by_path.values():
            if v.get("variantId"):
                out.setdefault(str(v["variantId"]), v)
        return out
    return cached("variants", build)

def module_hulls():
    """Hulls that only ever appear as a module of another ship or station (TriOS ship_module_resolver idea)."""
    def build():
        vs = variants_db()
        used = set()
        for v in vs.values():
            mods = v.get("modules") or []
            items = mods.items() if isinstance(mods, dict) else [kv for m in mods if isinstance(m, dict) for kv in m.items()]
            for _, vid in items:
                hid = (vs.get(str(vid)) or {}).get("hullId")
                if hid:
                    used.add(str(hid))
        out = set()
        for hid, h in ships_db().items():
            if "MODULE" in strlist(h["row"].get("hints")) or hid in used:
                out.add(hid)
        return out
    return cached("module_hulls", build)


def hullmods_db():
    return cached("hullmods", lambda: merged_csv("data/hullmods/hull_mods.csv"))

def systems_db():
    return cached("systems", lambda: merged_csv("data/shipsystems/ship_systems.csv"))

def wings_db():
    return cached("wings", lambda: merged_csv("data/hulls/wing_data.csv"))

def factions_db():
    def build():
        by_path, _ = merged_json("data/world/factions", "*.faction")
        out = {}
        for rel, data in by_path.items():
            fid = str(data.get("id") or os.path.splitext(os.path.basename(rel))[0])
            out[fid] = data
        return out
    return cached("factions", build)

def owned_items(kind):
    def build():
        have = {}

        def add(k, wid, qty, where):
            have.setdefault(k, {}).setdefault(wid, {}).setdefault(where, 0)
            have[k][wid][where] += qty

        world = load_dump("world") or {}
        state = load_dump("state") or {}
        for s in world.get("storage", []):
            for i in s.get("items", []):
                add(i.get("kind"), i.get("id"), i.get("qty", 1), "storage " + s.get("market", "?"))
            for sh in s.get("ships", []):
                add("ship", re.sub(r'\s*".*$', "", sh.get("ship", "")).strip(), 1, "storage " + s.get("market", "?"))
        for ship in (state.get("fleet") or {}).get("ships", []):
            add("ship", ship.get("hull", ""), 1, "fleet")
            lo = ship.get("loadout") or {}
            for slot in lo.get("slots", []):
                m = re.search(r"\[([^\]]+)\]", slot)
                if m:
                    add("weapon", m.group(1), 1, "fleet")
            for w in lo.get("wings", []) or []:
                add("fighter_name", w, 1, "fleet")
        cargo = state.get("cargo")
        for i in cargo.get("items", []) if isinstance(cargo, dict) else []:
            add(i.get("kind"), i.get("id"), i.get("qty", 1), "cargo")
        cm = state.get("currentMarket") or {}
        stored = {st.get("market") for st in world.get("storage", [])}
        for sm in cm.get("submarkets", []) or []:
            if sm.get("name") == "Storage" and cm.get("name") in stored:
                continue
            for i in sm.get("stock", []) or []:
                add(i.get("kind"), i.get("id"), i.get("qty", 1), f"{cm.get('name')}: {sm.get('name')}")
            for sh in sm.get("ships", []) or []:
                nm = sh.get("hull") or re.sub(r'\s*".*$', "", sh.get("ship", "")).strip()
                add("ship", nm, 1, f"{cm.get('name')}: {sm.get('name')}")
        here = {sm.get("id") for sm in cm.get("submarkets", []) or []}
        wnames = {r.get("name", "").strip().lower(): wid for wid, r in weapons_db()[0].items()}
        for col in state.get("colonies") or []:
            for ms in col.get("modStorages") or []:
                if col.get("name") == cm.get("name") and ms.get("id") in here:
                    continue
                if f"{col.get('name')} ({ms.get('name')})" in stored:
                    continue
                where = f"{col.get('name')}: {ms.get('name')}"
                for line in ms.get("cargo") or []:
                    m = re.match(r"(.+) x(\d+)$", line)
                    if not m:
                        continue
                    wid = wnames.get(m.group(1).strip().lower())
                    add("weapon" if wid else "item_name", wid or m.group(1).strip(), int(m.group(2)), where)
                for sh in ms.get("ships") or []:
                    add("ship", sh.get("hull", ""), 1, where)
        return have
    return cached("owned", build).get(kind, {})

def have_str(h):
    return ", ".join(f"{k} x{v}" for k, v in h.items())

def match(query, items, name_of):
    if query in items:
        return [query]
    q = query.lower()
    return [i for i, it in items.items() if q in (name_of(it) or "").lower() or q == i.lower()]

def weapon_derived(r, w, missile):
    spec_class = str(w.get("specClass", "")).lower()
    is_beam = "beam" in spec_class
    chargeup, chargedown = num(r.get("chargeup")) or 0.0, num(r.get("chargedown")) or 0.0
    burst_size, burst_delay = num(r.get("burst size")), num(r.get("burst delay")) or 0.0
    e_shot, e_sec = num(r.get("energy/shot")) or 0.0, num(r.get("energy/second")) or 0.0
    dps_raw, shot = num(r.get("damage/second")), num(r.get("damage/shot"))
    ammo, ammo_sec = num(r.get("ammo")), num(r.get("ammo/sec")) or 0.0
    out = {"barrels": 1, "mirv": None}
    if is_beam and (burst_size or 0) > 0:
        ramp = 0.0 if w.get("beamFireOnlyOnFullCharge") is True else chargeup
        mult = (ramp + chargedown) * 0.333 + burst_size
        burst = (dps_raw or 0) * mult
        refire = chargeup + chargedown + burst_size + burst_delay
        dps = burst / refire if burst > 0 and refire > 0 else None
        fpd = e_sec * (chargeup + burst_size) / burst if burst > 0 else None
        sus = burst * ammo_sec if dps and ammo is not None and ammo_sec > 0 else None
        out.update(kind="burst beam", hit=(dps_raw or 0) / 2, dps=dps, sustained=sus if sus != dps else None, fpd=fpd)
        return out
    if is_beam:
        dps = dps_raw if dps_raw and dps_raw > 0 else None
        out.update(kind="beam", hit=(dps_raw or 0) / 2, dps=dps, sustained=None, fpd=e_sec / dps if dps and e_sec > 0 else None)
        return out
    bsize = max(1, int(burst_size or 1))
    mode = str(w.get("barrelMode", "")).strip().upper()
    barrels = max(1, len(w.get("turretOffsets") or []) // 2) if mode == "LINKED" else (2 if mode == "DUAL_LINKED" else 1)
    hit = shot
    if missile and str(missile.get("missileType", "")).upper() == "MIRV":
        b = missile.get("behaviorSpec") or {}
        d, n = num(b.get("damage")), num(b.get("numShots"))
        if d is not None and n is not None:
            shot, hit = d * n, d
            out["mirv"] = f"{int(n)}x{d:.0f}"
    cycle = chargeup + chargedown + burst_delay * (bsize - 1 if bsize > 1 else 0)
    per_pull = (shot or 0) * barrels
    dps = per_pull * bsize / cycle if per_pull > 0 and cycle > 0 else None
    sus = shot * ammo_sec if dps and ammo is not None and ammo_sec > 0 and shot is not None else None
    total_flux = chargeup * e_sec + e_shot * bsize * barrels
    out.update(kind="projectile", hit=hit, dps=dps, sustained=sus if sus != dps else None,
               fpd=total_flux / max(1.0, per_pull * bsize) if total_flux > 0 else None, barrels=barrels)
    return out

def armor_factor(hit, dtype, armor):
    m = ARMOR_MULT.get(dtype, 1.0)
    if not hit:
        return None
    return m * max(0.15, hit * m / (hit * m + armor)) if armor > 0 else m

def analyse_weapon(wid, armor):
    rows, wpn, proj = weapons_db()
    r = rows.get(wid)
    if r is None:
        return None
    w = wpn.get(wid, {})
    missile = proj.get(str(w.get("projectileSpecId", "")))
    dtype = r.get("type", "").strip()
    d = weapon_derived(r, w, missile)
    hit, dps = d.get("hit"), d.get("dps")
    fa = armor_factor(hit, dtype, armor)
    hints = strlist(r.get("hints"))
    text = " ".join([r.get("customPrimary", ""), r.get("customAncillary", ""), desc_text(wid, "WEAPON")])
    notes = [x for x in [r.get("primaryRoleStr", "").strip()] if x]
    notes += [lbl for key, lbl in (("ANTI_FTR", "anti-fighter"), ("PD", "point defense"), ("PD_ONLY", "PD only"), ("STRIKE", "strike")) if key in hints]
    if re.search(r"\bmines?\b", text, re.I):
        notes.append("MINES")
    if d.get("mirv"):
        notes.append(f"MIRV {d['mirv']}")
    if d.get("barrels", 1) > 1:
        notes.append(f"{d['barrels']} linked barrels")
    if dtype == "KINETIC":
        notes.append("weak vs armor x0.5")
    if dtype == "FRAGMENTATION":
        notes.append("x0.25 vs armor and shields")
    is_missile = str(w.get("type", "")).upper() == "MISSILE"
    if is_missile:
        if r.get("trackingStr", "").strip().lower() in ("none", ""):
            notes.append("unguided")
        hp = num(r.get("proj hitpoints"))
        if hp:
            notes.append(f"interceptable {hp:.0f} hp")
    elif num(r.get("ammo")) is not None:
        notes.append(f"ammo {num(r.get('ammo')):.0f}")
    slot = str(w.get("type") or "?") + (f"/{w['mountTypeOverride']}" if w.get("mountTypeOverride") else "")
    return {
        "id": wid, "name": r.get("name", wid).strip(), "mod": r["_mod"], "size": str(w.get("size", "?")), "slot": slot,
        "op": num(r.get("OPs")), "range": num(r.get("range")), "dtype": SHORT.get(dtype, dtype), "kind": d["kind"],
        "hit": hit, "dps": dps, "sustainedDps": d.get("sustained"), "fluxPerDamage": d.get("fpd"), "emp": num(r.get("emp")),
        "vsArmor": hit * fa if fa else None, "armorDps": dps * fa if dps and fa else None,
        "vsShield": hit * SHIELD_MULT.get(dtype, 1.0) if hit else None,
        "notes": notes, "about": first_sentence(r.get("customPrimary") or desc_text(wid, "WEAPON")), "hints": hints,
        "tags": strlist(r.get("tags")), "have": owned_items("weapon").get(wid, {}),
    }

def system_name(sid):
    r = systems_db().get(sid or "")
    return r.get("name", sid) if r else (sid or "-")

def hullmod_name(mid):
    r = hullmods_db().get(mid)
    return r.get("name", mid) if r else mid

def weapon_name(wid):
    r = weapons_db()[0].get(wid)
    return r.get("name", wid).strip() if r else wid

def wing_name(wid):
    r = wings_db().get(wid)
    if not r:
        return wid
    v = variants_db().get(r.get("variant", ""))
    hull = ships_db().get(str((v or {}).get("hullId", "")))
    return (ship_name(str((v or {}).get("hullId", ""))) if hull else None) or wid

def ship_summary(hid):
    h = ships_db().get(hid)
    if not h:
        return None
    r, f = h["row"], h["file"]
    slots = {}
    slot_types = {sl.get("id"): str(sl.get("type", "")).upper() for sl in f.get("weaponSlots") or []}
    for sl in f.get("weaponSlots") or []:
        if str(sl.get("type", "")).upper() in HIDDEN_SLOTS or str(sl.get("mount", "")).upper() == "HIDDEN":
            continue
        key = f"{str(sl.get('size', '?'))[0]} {str(sl.get('type', '?')).lower()}{' hp' if str(sl.get('mount', '')).upper() == 'HARDPOINT' else ''}"
        slots[key] = slots.get(key, 0) + 1
    shield = str(r.get("shield type", "")).upper()
    if shield == "PHASE":
        defense = f"PHASE cost {fmt(num(r.get('phase cost')), 2)} upkeep {fmt(num(r.get('phase upkeep')), 2)}"
    elif shield in ("FRONT", "OMNI"):
        defense = f"{shield} arc {fmt(num(r.get('shield arc')))} eff {fmt(num(r.get('shield efficiency')), 2)} upkeep {fmt(num(r.get('shield upkeep')), 2)}"
    else:
        defense = shield or "NONE"
    modules = [str(v) for v in (f.get("moduleAnchor") and [] or [])]
    return {
        "id": hid, "name": r.get("name") or f.get("hullName") or hid, "designation": r.get("designation", ""), "size": str(f.get("hullSize", "?")),
        "tech": r.get("tech/manufacturer", ""), "mod": r.get("_mod"), "skinOf": h["base"] if h["skin"] else None,
        "dp": num(r.get("supplies/rec")), "fp": num(r.get("fleet pts")), "suppliesMo": num(r.get("supplies/mo")),
        "hull": num(r.get("hitpoints")), "armor": num(r.get("armor rating")), "flux": num(r.get("max flux")),
        "dissipation": num(r.get("flux dissipation")), "op": num(r.get("ordnance points")), "bays": num(r.get("fighter bays")),
        "speed": num(r.get("max speed")), "mass": num(r.get("mass")), "defense": defense,
        "system": system_name(r.get("system id")), "systemId": r.get("system id"),
        "peakCrSec": num(r.get("peak CR sec")), "crew": f"{fmt(num(r.get('min crew')))}/{fmt(num(r.get('max crew')))}",
        "minCrew": num(r.get("min crew")), "maxCrew": num(r.get("max crew")), "baseValue": num(r.get("base value")),
        "shieldType": shield or None, "shieldEfficiency": num(r.get("shield efficiency")),
        "cargo": num(r.get("cargo")), "fuel": num(r.get("fuel")), "burn": num(r.get("max burn")),
        "slots": slots, "builtInMods": [hullmod_name(m) for m in strlist(f.get("builtInMods"))],
        "builtInWeapons": sorted({weapon_name(w) for k, w in (f.get("builtInWeapons") or {}).items()
                                  if slot_types.get(k) not in ("DECORATIVE", "SYSTEM")}),
        "builtInWings": [wing_name(w) for w in strlist(f.get("builtInWings"))],
        "hints": strlist(r.get("hints")), "tags": strlist(r.get("tags")), "modules": modules,
        "about": first_sentence(desc_text(hid, "SHIP") or desc_text(h["base"], "SHIP"), 240),
        "systemAbout": first_sentence(desc_text(r.get("system id", ""), "SHIP_SYSTEM"), 200),
        "slotList": f.get("weaponSlots") or [],
    }

def faction_knows(fdata, kind, item_id, item_tags):
    key, list_key = {"ship": ("knownShips", "hulls"), "weapon": ("knownWeapons", "weapons"),
                     "fighter": ("knownFighters", "fighters"), "hullmod": ("knownHullMods", "hullMods")}[kind]
    k = fdata.get(key) or {}
    if item_id in strlist(k.get(list_key)):
        return "listed"
    hit = set(strlist(k.get("tags"))) & set(item_tags)
    return f"tag {', '.join(sorted(hit))}" if hit else None
