# Gamma Core — an AI advisor for Starsector

*Built for Starsector 0.98.5a.*

Gamma Core is a Starsector mod that gives your campaign an AI advisor. Press **F9** for advice on what is in
front of you right now, or **F10** to ask anything about your campaign. The advisor answers from the **live
state of your own game**: fleet, cargo, colonies, markets you have docked at, intel, ongoing battles, and the
data files of the mods you have installed. Its answers are not general wiki knowledge.

On screen it appears as a Gamma Core, the lowest and only half-legal tier of AI core in the Persean Sector:
a quiet administrative intelligence plugged into your fleet's data. You can rename it in the settings.
Name it Alpha Core and the icon changes to match.

## Why

Starsector with a heavy mod list (Nexerelin, Ashes of the Domain, Industrial Evolution, Secrets of the
Frontier…) has more numbers than anyone can keep in their head:
- which weapon from three mods is best for this slot;
- why a colony's income suddenly dropped;
- which derelict is worth salvaging;
- whether this fleet will beat you.

The game already knows the answers but hides them across dozens of screens and files. Gamma Core puts them in
one place and hands them to a language model that can read them and reason about them.

## What it does

- **F9: advice for this moment.** On the refit screen it suggests loadouts using the weapons you actually
  own. After a battle it says which ships to recover. At a market it says what to buy and sell. In a dialog it
  says which option to pick, and so on.
- **F10: chat.** Ask a question in any language. The advisor reads the dumps and the reference data and
  answers in the language you set. `/goal <text>` sets a campaign goal it keeps in mind. A question that
  starts with `!` allows it to use hidden data (markets you have not visited, enemy loadouts under the fog of
  war). Without the `!`, it only knows what your character knows.
- **Highlights.** Ships, weapons, buttons and dialog options the answer names light up in the UI. Places it
  names get markers on the map.
- **Autofit.** A suggested loadout appears in the refit screen's autofit list. The game installs it from your
  cargo and storage.
- **Routes.** Ask for "a route through the Pre-Collapse Facilities", ruins, bounties or your own list of places. The
  mod orders the stops within your fuel range, sets the course, marks the target and moves on when a stop is done.
  Without the model: `/route facilities`, `/route ruins`, `/route bounties`, `/route Name; Name`, `/route skip`,
  `/route cancel`, `/route`.
- **Alerts** without any model calls: supplies running out, not enough fuel to reach a market, a stronger
  fleet chasing you, a colony under attack. Raids on your colonies and colony crises get a red EMERGENCY banner
  that pauses the game.
- **Checks** without the model: a fight verdict in the encounter dialog that adds up every fleet on both sides, a
  fleet check when you leave a market (crew, captains, readiness), a monthly report, a summary after a battle,
  finished construction with possible upgrades, a verdict on surveyed planets, what is left to do in a system you
  enter, and good prices when you dock. Turn any of them off in LunaLib, or in the chat: `/checks`, `/off market`,
  `/on market`, `/off all`.
- **Live campaign data in JSON**, written to `saves/common/claude_*.json.data`, for your own tools.

## Requirements

- Starsector 0.98.5a.
- [LazyLib](https://fractalsoftworks.com/forum/index.php?topic=5444.0) (required).
  [LunaLib](https://fractalsoftworks.com/forum/index.php?topic=25658.0) (recommended: settings menu).
- **Python 3.9+** on the PATH (`python3` on Linux and macOS; the `py` launcher or `python` on Windows).
- One model provider:
  | Provider | What you need | Cost |
  |---|---|---|
  | **Claude Code** (default) | [Claude Code](https://claude.com/claude-code) installed and signed in | your Claude subscription or API usage |
  | **Codex** | [OpenAI Codex CLI](https://github.com/openai/codex) installed and signed in (ChatGPT account or API key) | your ChatGPT plan or API usage |
  | **Gemini CLI** | [Gemini CLI](https://github.com/google-gemini/gemini-cli) installed and signed in | free tier or your Google plan |
  | **OpenRouter** | an [OpenRouter](https://openrouter.ai) API key, or any OpenAI-compatible server (Ollama, LM Studio…) | per token, or free when local |

Supported mods are used when present and ignored when not: Nexerelin, Ashes of the Domain (VoK, SoP, Theory
of Toolbox), Industrial Evolution, Terraforming & Station Construction, Second-in-Command, Starship Legends,
Ship Mastery System, Random Assortment of Things, Secrets of the Frontier and others. The advisor reads every
installed mod's data files, so weapons and ships from any mod are covered.

## Installation

1. Download the latest release, unpack it into `Starsector/mods/`, and enable **Gamma Core** in the launcher
   (or in TriOS).
2. Install Python 3 and one of the providers above, and sign in to it once in a terminal (`claude`, `codex`
   or `gemini`), so it can run without asking.
3. Start the game and load a campaign. The advisor starts in the background and stops when the game closes.
   The first start takes a few seconds longer while it builds its reference from your mod list. It rebuilds the
   reference by itself whenever your mods change.
4. Press **F9** anywhere, or **F10** to open the chat.

If nothing answers, look at `mods/Gamma Core/advisor.log`.

### What happens on the first start

Nothing has to be written by hand. On the first start, and again whenever your mod list or a mod's version
changes, the advisor prepares its reference by itself:

1. **Tables from the game files** (a few seconds, no model calls). Every weapon, hull, hullmod, fighter, ship system,
   industry, commodity, special item, condition, ability and bar event of the game and your enabled mods, merged by
   the game's own rules. Also every mod's LunaLib settings, quest dialog rules and mission sources.
2. **Mod check** (`mods.md`, no model calls). For every enabled mod:
   - whether it was made for your game version;
   - missing dependencies;
   - what it adds;
   - whether Gamma Core has a dedicated data section for it.

   Installed mods that are not enabled are listed too.
3. **Mod notes** (`mod_briefs.md`, in the background). The advisor asks its model once per mod version what
   that mod changes in play, based on the mod's description and content. A list of about 35 mods takes six
   requests, about a minute and a half. Later starts only describe new or updated mods. You can turn this off
   in the settings.

Three files describe game mechanics that are not in any data file and are written by hand: how bounties
pay, colony crises, and the Command tab of the AoTD mods. They ship with the mod.

## Settings

With LunaLib, open the mod settings → **Gamma Core**:

| Tab | Setting | |
|---|---|---|
| Advisor | Advisor name | the on-screen name; Alpha/Beta/Gamma/Omega in the name picks the icon |
| | Answer language | any language the model writes, by its English name: English, Russian, German, Polish… |
| | Model provider | Claude Code, Codex, Gemini CLI, OpenRouter |
| | Model for advice / for questions | empty = the provider's default; otherwise a model name (`gpt-5`, `gemini-2.5-flash`, `anthropic/claude-sonnet-4.5`…) |
| | CLI path, Python executable | only if they are not found by themselves |
| | API key, API address | OpenRouter, or e.g. `http://localhost:11434/v1` for Ollama |
| | Start the advisor with the game | turn off to run it yourself |
| | Describe new mods | the background mod notes described above |
| Highlights | what the answers light up, glow or frame style, map markers | |
| Alerts | which alerts, thresholds, sound | |
| Keys | F9 advice, F10 chat, F11 pin the last answer (Shift+F11 moves it) | |

Changed advisor settings take effect the next time you load a save.

## Privacy and cost

Every F9 and F10 sends a snapshot of your campaign to the provider you chose: your fleet, cargo, colonies,
the current screen and dialog text, and your question. Nothing else on your computer is sent. With
Codex, Gemini and OpenRouter, the model can open only the files in the advisor's own data folder (Codex and
Gemini run in their read-only modes). A typical question is 80–120 thousand characters of context. Each
press of F9 or F10 is one request (more if the model looks something up), and it is billed like any other use
of that provider.

The OpenRouter API key is stored in plain text in `saves/common/LunaSettings`. Use the `OPENROUTER_API_KEY`
environment variable if you prefer.

## Files it writes

All files go to `Starsector/saves/common/` (the game adds `.data` to every name):

| File | Content | Updated |
|---|---|---|
| `claude_state.json` (+ `_part_*`) | screen, player, fleet, cargo, current market, dialog, colonies, crises, intel, factions | every 3 s |
| `claude_world.json` (+ `_part_*`) | systems, planets, storages, markets, remote prices, research, blueprints, salvage | every 60 s |
| `claude_catalog.json` (+ `_partN`) | a snapshot of every market you docked at | on undock and save |
| `claude_events.json` (+ `_part_*`) | campaign log, daily and monthly history | on change |
| `claude_combat.json`, `claude_battles.json` | the current battle, past battles and per-ship stats | in battle |
| `claude_mark.json` (+ `_part_*`) | the state at the moment you pressed F9 | on F9 |
| `claude_omni_*.json` | hidden data, used only for `!` questions | slowly |
| `claude_diag.json` | what the mod failed to read this session | every 60 s |

The game allows a mod about 500 MB of writes per session. Gamma Core skips unchanged files and slows down if
a session gets very long.

## MCP server: your campaign in any AI client

`ss-mcp` is a [Model Context Protocol](https://modelcontextprotocol.io) server. It gives any MCP client
(Claude Code, Claude Desktop, Codex, Gemini CLI, Cursor…) the same data the in-game advisor sees. You can
talk about your campaign in your usual AI chat, with or without the game window, and the client can look up
your fleet, colonies, markets and every ship and weapon of your mods by itself. It needs only Python, with
no packages. Four tools act in the running game, the rest only read.

| Tool | What it gives |
|---|---|
| `campaign_brief` | one-screen summary: date, credits, location, fleet, supplies, fuel, hostiles nearby |
| `campaign_sections`, `campaign_data` | any section of any dump as JSON, with a path to go deeper (`fleet.ships.0`, `colonies.<name>.buildMenu`) |
| `stored_ships` | ships in every storage with condition, loadout, empty slots and d-mods |
| `campaign_events`, `daily_history` | the campaign log and day-by-day credits, supplies and fleet size |
| `trade_routes` | the best commodity runs between markets you have docked at |
| `codex` | ships, weapons, wings, hullmods and systems of the game and your mods, with DPS against armor and what you own; `who` says which factions can build something |
| `reference_index`, `search_reference`, `read_reference` | industries, items, conditions, skills, mod settings, the mod check and mod notes, quest rules |
| `rebuild_reference` | rebuild the reference after installing or updating mods |
| `set_route` | acts: plan a route, skip a stop, cancel it |
| `set_checks` | acts: turn the automatic checks on and off |
| `add_loadout` | acts: put a loadout into the Autofit menu of one of your ships |
| `show_in_game` | acts: show a message and highlight things in the game |

The acting tools return what the game answered. They cannot buy, sell, fly or fight for you. Turn them off with
"Let MCP clients act in the game" in the LunaLib settings.

Hidden data (markets you have not visited, enemies under the fog of war) is off unless you start the
server with `SS_MCP_HIDDEN=1`. Even then, the client must say the player asked for it.

Add it to your client, using the path to `ss-mcp` in your Gamma Core folder (use `python` instead of `python3`
on Windows):

```
# Claude Code
claude mcp add starsector --scope user -- python3 "/path/to/Starsector/mods/Gamma Core/advisor/tools/ss-mcp"
# Codex
codex mcp add starsector -- python3 "/path/to/Starsector/mods/Gamma Core/advisor/tools/ss-mcp"
# Gemini CLI
gemini mcp add --scope user starsector python3 "/path/to/Starsector/mods/Gamma Core/advisor/tools/ss-mcp"
```

Claude Desktop, Cursor and other clients that use a JSON config:

```json
{
  "mcpServers": {
    "starsector": {
      "command": "python3",
      "args": ["/path/to/Starsector/mods/Gamma Core/advisor/tools/ss-mcp"]
    }
  }
}
```

If the server cannot find the game by itself (for example, when it is not in `~/Games/starsector` or the
default Windows and macOS folders), set `SS_GAME` to the Starsector folder in the server's environment.
While the game runs, it shows "<advisor name> accessed: …" each time a client reads your campaign;
`SS_MCP_PING=0` turns that off.

## Command-line tools

The scripts are in `mods/Gamma Core/advisor/tools/` and work without the game running:

```
python3 ss-state brief                 # one-screen summary of the campaign
python3 ss-state world storage         # any section of any dump
python3 ss-codex weapons reaper        # weapon stats from the game and your mods, with what you own
python3 ss-codex who "heavy mauler"    # which factions know the blueprint, and whether you do
python3 ss-advisor --ask "question"    # ask without the game window
```

## Russian and other non-Latin text in the UI

The game's fonts have no Cyrillic. To show answers in Russian, generate font atlases with the missing
glyphs from Fira Sans (the result is built from the game's own fonts, so it is not shipped):

```
pip install pillow
python3 tools/cyrillic-fonts.py         # writes mod/graphics/fonts, then run build.sh
```

## Building from source

```
SS_GAME=/path/to/Starsector ./build.sh
```

Close the game first. `build.sh` compiles against the game and the supported mods' jars (they must be
installed), then installs everything into `mods/Gamma Core`. How the code is organised is described in
[CLAUDE.md](CLAUDE.md).

## Status

Developed and played on Linux. The Windows and macOS paths (Python launcher, game folders, no console
windows) are written but have not been tested yet; reports are welcome.

## License

[GPL-2.0](LICENSE). Starsector, its art and its data belong to Fractal Softworks; the installed mods belong to
their authors. This repository holds none of their files: the advisor reads them from your own installation.
