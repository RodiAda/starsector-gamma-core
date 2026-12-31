# State Dump — how the repository works

A Starsector mod (Java) writes the state of the running campaign to JSON. Python tools read those files
together with the game's and the mods' data. The in-game advisor (F9 / F10) is built on top of the same files.
Before adding a feature, find where it is already done: below, every task has **one** place. No duplicates —
that is the project's rule.

Code and the strings in it are in English, without comments (docstrings in Python are fine).
User-visible translations are the advisor's job (it answers in the language set in LunaLib).

## Data flow

```
game + mod (src/, Java)
   └─ saves/common/claude_*.json.data      ← only through Store.write / writeSplit
        └─ tools/sscodex.py                 ← the only loader and parser
             ├─ ss-state     (live state summary, CLI)
             ├─ ss-codex     (weapons, ships, "where to buy" reference, CLI)
             ├─ gen-reference.py → reference/*.md|json   (static reference)
             └─ ss-advisor   (F9 and in-game chat → model provider → answer back into the game)
                   └─ llm.py (Claude Code, Codex, Gemini CLI, OpenRouter / OpenAI-compatible API)
```

The game appends `.data` to every file name it writes; the code writes `claude_x.json`.
File names keep the `claude_` prefix for compatibility; what the player sees is the advisor name from LunaLib.

## The mod (src/rodada/statedump)

### Framework
| Class | Role |
|---|---|
| `StateDumpPlugin` | entry point: on load registers listeners and the script; writes state, the catalog and events before a save |
| `StateDumpScript` | frame loop: state every 3 s, the world block every 60 s (world, catalog.flush when not docked, omni markets at most every 5 min, diag) |
| `Store` | **all** disk writes. A 500 MB budget per session; past 40 % it slows the periodic dumps. Unchanged text (by hashCode) is not written again. `writeSplit` moves keys over 3000 characters to `name_part_<key>.json` and lists them in `parts`; `readSplit` reads such a file back |
| `Json` | shared helpers: `put` (a section with its error caught → `"error: …"`), `stacks` (cargo), `where`, `nearestSystem` (by hyperspace coordinates) |
| `Diag` | counts swallowed exceptions and cut lists → `claude_diag.json`. Every `catch` with an empty body calls `Diag.swallow(e)`, every limit `Diag.note`. **New catches and limits follow the same pattern** |
| `Refl` → `reflect/ReflImpl` | reflection over the obfuscated UI. `ReflImpl` is loaded by its own classloader, so the method names match: a facade, not a duplicate |
| `Cfg`, `LunaBridge` | LunaLib settings (`mod/data/config/LunaSettings.csv`, keys `sd_*`). `Cfg.advisorName()` is the advisor's on-screen name (default Gamma Core), `advisorIcon()` the matching AI core sprite from the game |
| `Advisor` → `reflect/Proc` | starts the advisor: when a campaign loads, the mod runs `advisor/tools/ss-advisor --attached` from the mod folder (Python found per OS or from the setting) and keeps its stdin open; when the game exits the pipe closes and the advisor quits. Changed settings restart it on the next save load. `Proc` goes through the same classloader as `ReflImpl` because the game forbids `ProcessBuilder` and `java.io.File` to mods. On game start it writes `claude_loaded_mods.json` (mod id → folder) |

### What is written and by whom
| File | Who | What |
|---|---|---|
| `claude_state` | `StateDumper` + sections | screen, player, fleet, cargo, current market, dialog, colonies, crises, intel, factions (relations, wars), Nexerelin… Root keys are in `StateDumper.build`. The heavy colony fields (buildMenu, industryOptions, terraforming, commRelay, modStorages, ruinedInfra, itemFit, synergies, conditionTexts — 90 % of the size) live in the root key `colonyPlans` {colony name: fields}: rebuilt when industries, size or conditions change or every 3 min, and the loader merges it back into `colonies[]`. The Boggled logger is lowered to WARN meanwhile — otherwise it writes ~100 lines per rebuild and rotates the game log |
| `claude_mark` | `StateDumper` | a copy of state on F9 (the moment the question is about), split into `_part_` files like state: one file outgrew the 1 MiB limit |
| `claude_world` | `WorldDumper` + sections | the slow part: systems, planets, storages (`storage` is the **only** source of the player's storages), markets, remote prices, AoTD research, Ship Mastery, `factionKnowledge` (the **only** source of blueprints, by id) … |
| `claude_catalog` (+`_partN`) | `MarketCatalog` | market snapshots taken while docked, kept between sessions. All markets are in `_part1.._partN`; a market's shard is fixed by the hash of its id, so docking rewrites one shard and the root stays small. Written on undock and on save. The player's storage and colony stockpiles are **not** in a snapshot: they are in `world.storage` |
| `claude_events` | `EventLog` | event log (last 800): the root holds the newest ≤200, older ones are the part `eventsArchive` (rewritten about every 150 events); `dailyHistory` at most once a minute, `monthlyHistory`. The loader joins them back into `events` |
| `claude_combat` | `CombatDumper` | the battle now: own ships, visible enemies, damage (`CombatStats`) |
| `claude_battles`, `claude_battle_history` | `CombatStats` | battle results and running stats per ship and loadout |
| `claude_omni_*` | `OmniDumper`, `CombatDumper.buildOmni` | **cheat data**: every market live, enemies under the fog of war and reserves. Only an addition to the normal files. The advisor reads it only when the question starts with `!` |
| `claude_ref_hullmods`, `claude_ref_skills` | `RefDumper` | hullmod and skill texts with the numbers filled in (taken from the game only) |
| `claude_question` / `claude_chat` / `claude_advice` / `claude_goal` | `ChatWindow`, `ChatLog` ↔ `ss-advisor` | the question from the game, the conversation, the answer, the campaign goal |
| `claude_loaded_mods` | `Advisor` | mod id → folder of every enabled mod, so the tools pick the folder the game really loaded |
| `claude_diag` | `Diag` | where the mod lost data this session; `topWriters` — which files used the write budget (written even without errors once 20 %+ of the budget is used) |

### Building and month forecasts
A preview industry can attach itself to live objects: Industrial Evolution's Salvage Yards adds itself to every fleet in the
system on `apply()` and `unapply()` does not take it off. Those copies end up in the save and can make it unloadable
(circular market references). `PhantomListeners.detach` runs after each preview, `purge` on load and before a save (fleets of every
location and the station fleets, which leave their location while the station is disrupted).

`MarketAPI.clone()` is shallow: the clone shares the `industries` list with the real colony. The game's own `createTooltip` adds the
previewed industry to that list and takes it off at the end, so an exception halfway leaves it in the real colony (31.12.2026: 38
previews stayed on one colony during a save, the game crashed on `station_base` and the save did not load). Every preview and
industry tooltip goes through `MarketGuard`, and nothing is previewed while the game is saving (`StateDumper.saving`).

`BuildForecast` is the **only** place for what an unbuilt building would produce (the industry is applied to a market clone the
way the game's own tooltip does it), which buildings must stand before it (`addMissingSteps` → `buildMenu.onlyAsUpgrade`),
where the build menu hides it (`menuPath`, from the spec's `downgrade` chain) and what
cancelling a construction refunds (`industryRefundFraction` once progress has started, full before). `MonthForecast` gives the expected month
result: Theory of Toolbox's own estimate per colony, last month's salaries and fleet on top. `SynergySection` reads the AoTD
synergies, `AotdSection.developmentPlans` the colony plans (fixed once the colony is founded).
`TotMarket` writes `aotdEconomy.commodities` (sector and own production, shares, demand events) and
`productionLines` (recipes per colony building; previews are cached for 5 minutes). `Convoys` lists only legal trade
routes of the player's colonies. `SopSection` has policies, monopolies (production share) and faction goals.

### Checks
`Checks`: the fight verdict in the encounter dialog (both battle sides summed), the fleet check on leaving a market and
the monthly report (last month's numbers kept in sector memory, `$gammacore_month`). `Hooks`: the game's listeners and
watchers for construction, docking, surveys, entering a system and finished battles. Every one asks `Cfg.on`: the LunaLib
setting, or the `/on` `/off` chat command until that setting is changed.

### Routes
`Route` plans and follows a route: the request comes as `route` in a chat message (`ROUTE:` line of the model or the
`/route` command in `ss-advisor`), the route is kept as JSON in sector memory (`$gammacore_route`), so it is saved with
the campaign. `finished` is the **only** place that decides when a stop is done.

### Storages
`StorageSection.places` is the **only** list of the player's storages (market storage, stations outside the economy,
colony buildings with their own free storage). `world.storage`, `ItemFit` and the "ship stored at" events use it;
`ss-state where <name>` searches the fleet and all of them. Stored ships are written by `ColonyPlanner.shipLine`, with
condition and loadout from `ShipSection.addStoredDetail` (the fleet's own `loadout` without the slot list, plus
`emptySlots`); `ss-state ships [filter]` and the MCP tool `stored_ships` print them.

### Fleet comparison
`ShipSection.combatForce` is the **only** place that counts a fleet's fighting ships (DP, FP, phase DP; mothballed and
civilian ships left out). `addForceComparison` adds it with `combatDPVsPlayer` to every other fleet's summary. The
advisor's verdict rule ("Can the player win" in `ss-advisor`) takes the worse of it and `strengthVsPlayer`.

### Colony items
`ItemFit` is the **only** place that says whether an owned colony item (special items in fleet cargo and storages) can be used:
`colonies[].itemFit` per colony — every industry the item installs in, whether it is built, the item's requirements from the
game's own `InstallableItemEffect` (`getRequirements`/`getUnmetRequirements`, e.g. Synchrotron Core: no atmosphere), and the
AoTD research that unlocks an unbuilt industry. `world.colonyItems` holds each item's effect text from its in-game tooltip.
Never judge an item by its name or by the industry list alone.

With AoTD Theory of Toolbox, relays, buoys and arrays are system structures paid in Spaceframe Modules from faction
production (`state.systemStructures`, `spaceframeModules` says where they come from); `commRelay` follows that and gives no
vanilla cargo cost.

### In-game interface
`ChatWindow`/`ChatHostDialog`/`Panel` — the chat window. `Toast` — the answer popup.
`Highlighter`, `MapMarkers` — highlight what the advisor named, in the UI and on the map.
`Alerts` — warnings (supplies, fuel, pursuit, CR…); `ColonyThreats` raises the red EMERGENCY ones (raids by days to
arrival, colony crises by progress), each step once. `CoreHook` + `FitInstaller`
put a suggested loadout into the refit screen's autofit list. `ShiftDigitFix` works around
LWJGL turning Shift+digit into the wrong key.

## Tools (tools/)

The mod starts the advisor with the campaign: `build.sh` copies `ss-advisor`, `llm.py`, `sscodex.py`,
`gen-reference.py`, `ss-state`, `ss-codex` and `reference/` into `mods/Gamma Core/advisor/`; the log is
`mods/Gamma Core/advisor.log`. Script changes take effect after `./build.sh` and a game restart. A second
instance does not start (the lock is the port 127.0.0.1:47611). Settings are in the LunaLib tab "Advisor":
name, language, provider, models, autostart, Python path, CLI path, API key and address.
Cross-platform rules: paths only through `sscodex`, files and subprocesses in UTF-8, executables found by
`llm.executable()`, subprocesses without a console window on Windows (`NO_WINDOW`).

### sscodex.py — the one place for everything shared
- **Mods:** `mod_list()` — enabled mods in the game's load order (sortString/name, vanilla last). Several folders with one id: the one in `claude_loaded_mods.json` (else in `starsector.log`), else the newest. `sources()` and `override_order()` walk in the two directions.
- **Merging data by the game's rules** (checked against TriOS `game_data_merge.dart`): in CSV the first source wins; `.wpn/.ship/.skin/.faction` are deep-merged over vanilla, the last mod wins. CSV rows whose first cell starts with `#` are comments. `read_csv`, `merged_csv`, `merged_json`.
- **Databases:** `weapons_db`, `ships_db` (skins resolved over the base hull), `variants_db`, `wings_db`, `hullmods_db`, `systems_db`, `factions_db`, `industries_db`, `descriptions`, `module_hulls`.
- **Calculations:** `weapon_derived` (DPS by the game's formulas, MIRV from `.proj`, linked barrels), `analyse_weapon` (damage vs armor), `ship_summary`, `wing_summary`, `hullmod_summary`, `ship_name`/`weapon_name`/….
- **Paths:** `GAME` (root: mods, saves), `CORE` (data, starfarer.api.zip: the root on Linux, `starsector-core` on Windows, `Contents/Resources/Java` on macOS), `COMMON`, `GAME_LOG`. Taken from `SS_GAME`/`SS_CORE`/`SS_COMMON` that the mod passes, otherwise searched for.
- **Dumps:** `DUMPS`, `load_dump(name)`, `load_json(path)` — joins parts and shards, merges `colonyPlans` into colonies and `eventsArchive` into events. A file the game is rewriting at that moment is read again; a part that stays unreadable is listed in `unavailableParts` instead of silently vanishing.
- **Player:** `owned_items()` (fleet, storage, cargo, market), `player_blueprints()`, `faction_knowledge()`, `faction_knows()`.

New shared logic goes here, not into a separate tool.

### llm.py — model providers
`provider()` (`SS_ADVISOR_PROVIDER`: claude, codex, gemini, openrouter), `models()` (advice, answer, routing;
empty = the CLI's default), `run()` returns one `Result` (text, subtype, turns, reads, found) for every
provider, `quick()` is a call without tools. Claude Code: `claude -p` with Read/Grep/Glob. Codex:
`codex exec --sandbox read-only --ephemeral --json -o`. Gemini: `gemini -p --approval-mode plan -o json`.
Codex and Gemini get the system rules at the top of the prompt. OpenRouter (or any OpenAI-compatible
address in `SS_ADVISOR_API_BASE`): `/chat/completions` with three read-only tools (`read_file`, `grep`,
`list_files`) confined to the advisor's data folder. A new provider is one more branch in `run()`.

### The rest
- `ss-state [state|world|catalog|events|combat|diag|brief|trade|history] [top-level keys…]` — reads the dumps (`ss-state world storage`). `omni-*` files open only with `--ok`. Every call writes `claude_ping`, and the game shows "<advisor name> accessed: …"; `SS_NO_PING=1` turns it off.
- `ss-codex weapons|ships|wings|hullmods|systems|who` — the reference. Without a query it shows only what the player has. Check loadout advice against it, not against memory.
- `gen-reference.py` → `reference/`. Regenerated by itself when mods or code change (`ss-advisor.reference_stamp`). By hand: `python3 tools/gen-reference.py`. It also writes `skills.md`, `quests/`, `mods.md`/`mods.json` (game version fit, missing dependencies, contributed rows, dump coverage from `COVERED` — add a mod there when it gets a dump section) and `INDEX.md`. `ss-advisor.write_mod_briefs` then writes `mod_briefs.md` in the background: one model call per 6 new mods, cached per `id@version` in `<cache>/ss-advisor/mod_briefs.json` (`ss-advisor --mod-briefs` to run it by hand, `SS_ADVISOR_MOD_BRIEFS=0` to turn it off). `bounties.md`, `crises.md` and `command_tabs.md` are written by hand (from the game's code): the generator does not touch them, edit them directly.
- `ss-mcp` — the MCP server (stdio, JSON-RPC by hand, standard library only): the `CONTROL` tools send a message through `sschat.deliver` and wait for the mod's receipt (`ChatLog.reply` → `claude_replies`; `sd_mcp_control` off = refused), the others are read-only tools over the dumps (through `sscodex.load_dump`), `ss-state` and `ss-codex` (run as subprocesses, not reimplemented) and the reference folder. Hidden data only with `SS_MCP_HIDDEN=1` and `player_asked`. A new tool is one entry in `TOOLS`.
- `sschat.py` — the only Python code that reads or writes `claude_chat`; used by `ss-advisor` and `ss-mcp`.
- `ss-advisor` — the advisor: watches `claude_question` and `claude_mark`, builds the context (`build_context`, `prepare_files` → `<cache>/ss-advisor/data`), calls the provider through `llm.py`, writes the answer to `claude_chat`/`claude_advice`. By hand: `ss-advisor --ask "question"`, `ss-advisor --once` (advice for the last F9).

## Build and checks

```
./build.sh          # only with the game CLOSED: overwrites mods/Gamma Core
```
`build.sh` takes the dependency jars from the mod folders `sscodex.mod_list()` picks. A new dependency is
added by id to `MODS`. With the game running, check compilation with the same `javac` into another folder.

After changes:
- `ss-state brief`, `ss-codex weapons reaper`, `python3 tools/gen-reference.py`.
- Compare `reference/*.json` with a copy taken before the change (they are generated, not in git): no ids or fields lost.
- In game, `ss-state diag` shows where the mod swallowed errors or cut a list, and `topWriters`.
- Write budget: the game refuses `writeTextFileToCommon` after 524,288,000 characters per session. `Store` slows the periodic dumps x3/x10/x40 at 40/60/80 % and stops them at 90 %. If dumps are stale, look at `writeBudgetUsed%` in state and `topWriters` in diag, and cut the biggest writer instead of raising the limit.

Commit only when asked.

## Decisions not to revisit
- Blueprints — only `world.factionKnowledge` (ids). Names come from the reference. The `blueprints` section and the `known` field were removed on purpose.
- Storages — only `world.storage`. `state.currentMarket` keeps the storage because it is fresher while docked. The catalog does not keep storages.
- Factions — only `state.factions`. `world.factionPower` was removed as a duplicate.
- `claude_omni_combat` holds only what `claude_combat` lacks.
- The overlap of `omni_markets` and `catalog` is not a duplicate: live versus seen.
