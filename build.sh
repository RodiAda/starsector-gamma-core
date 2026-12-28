#!/bin/sh
set -e
cd "$(dirname "$0")"
G="${SS_GAME:-$HOME/Games/starsector}"
D="$G/mods/Gamma Core"
M="$G/mods"
MODS="nexerelin sun_starship_legends second_in_command lw_lazylib aotd_vok aotd_sop shipmasterysystem assortment_of_things aotd_theory_of_toolbox IndEvo lunalib ashlib"
MODCP=$(python3 - "$MODS" <<'PY'
import os, sys
sys.path.insert(0, "tools")
import sscodex
want = sys.argv[1].split() + ["Terraforming & Station Construction"]
dirs = {mid: d for d, _, mid in sscodex.mod_list()}
out = []
for mid in want:
    if mid not in dirs:
        sys.exit("build: mod " + mid + " is not enabled")
    for j in (sscodex.loose_json(os.path.join(dirs[mid], "mod_info.json")) or {}).get("jars", []):
        out.append(os.path.join(dirs[mid], j))
print(":".join(out))
PY
)
CP="$G/starfarer.api.jar:$G/starfarer_obf.jar:$G/fs.common_obf.jar:$G/json.jar:$G/log4j-1.2.9.jar:$G/lwjgl_util.jar:$G/lwjgl.jar:$MODCP"
rm -rf build && mkdir -p build mod/jars
javac --release 17 -cp "$CP" -d build src/rodada/statedump/*.java src/rodada/statedump/reflect/*.java
jar cf mod/jars/statedump.jar -C build .
rm -rf "$D" "$G/mods/State Dump" && cp -r mod "$D"
mkdir -p "$D/advisor/tools"
cp -p tools/ss-advisor tools/llm.py tools/sscodex.py tools/sschat.py tools/gen-reference.py tools/ss-state tools/ss-codex tools/ss-mcp "$D/advisor/tools/"
cp -rp reference "$D/advisor/reference"
cp LICENSE "$D/LICENSE"
cp "$G/graphics/icons/cargo/ai_core_gamma.png" "$D/icon.png" 2>/dev/null || true
