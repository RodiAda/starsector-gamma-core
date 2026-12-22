# Colony crises (Hostile Activity)

Written from the game's own crisis code (impl/campaign/intel/events). Live numbers for your colonies are in
state.crises: each factor and cause with its in-game explanation, and each stage.

## How the bar works

- Progress 0..600. At 300 a minor event can fire; at 600 the big crisis event of the strongest factor fires.
- After the crisis is resolved (or fizzles) progress resets to a random value 0..400 (200..400 if it did not fire).
- "Blowback" from postponing tricks adds part of its points per month and raises the reset value:
  crises cannot be dodged forever, only dealt with. Each defeated crisis gives a lasting reward.

## What slows the bar (all colonies)

- Defensive measures: based on the biggest colony's size and stability (bigger and more stable = stronger).
- Patrol HQ: -5 points per month. Military Base: -2 x colony size. High Command: -3 x colony size.
  Only the single best military colony counts; several bases do not stack.
- Colony defenses multiplier on all progress: Patrol HQ x0.9, Military Base x0.7, High Command x0.5
  (highest structure anywhere). Slows, never stops or reverses.
- Destroying hostile ships in or near your colony systems knocks points off (one-time).
- Destroying a pirate base or Luddic Path base that supports activity at your colonies (one-time, big).

## Per crisis: what feeds it, how to defuse or exploit it

| Crisis | Grows from | Defuse / remove | If you defeat the big event |
|---|---|---|---|
| Pirates | any colony; larger and less stable colonies attract more | destroy the supporting pirate base; deal with the pirate king at a nearby station (monthly cost, counts as blowback); Kanta's protection (from her quest) stops most pirate activity for good unless you lose it | pirate raid defeated: fewer shipping disruptions for a long time |
| Luddic Path | advanced tech and AI cores; active Pather cells | destroy the Path base supplying the cells; pay or reach an understanding with the Pathers (deal factor); disrupt cells; fewer AI cores and high-tech industries | attack repelled |
| Hegemony AI inspection | AI cores installed in colonies | remove AI cores before the inspection arrives (or let it confiscate them); Persean League membership makes inspections politically harder | defeating an inspection by force: relations with Hegemony drop, the next one is far bigger ("a declaration of war in all but name"); beating that one ends inspections |
| Persean League | a large independent polity (number and size of colonies) | go to Kazeron and negotiate joining the League; a saturation bombardment of a League world or a tactical bombardment of Kazeron also stops it | blockade defeated: standing with Hegemony improves, colonies seen as a real power |
| Tri-Tachyon commerce raiding | your production of commodities Tri-Tachyon sells | make the effort unprofitable: defeat the mercenary attack; lower that production | Tri-Tachyon is convinced raiding is unprofitable and stops |
| Sindrian Diktat | your fuel production | negotiate with the Diktat (agreement); cut fuel production; knock the Diktat out of the fuel trade (disrupt Sindria's fuel production) | attack defeated: Diktat abandons the effort, standing with Hegemony improves |
| Luddic Church | number and size of colonies near Church space | negotiate with the Church; tactical bombardment of Hesperus (Knights of Ludd stronghold) | expedition defeated: Luddic faithful start emigrating to your colonies |
| Remnant | an active Remnant Nexus in a colony system | destroy the Nexus; defeating the attack fleet only postpones it | - |

## Speeding a crisis up on purpose

Crises are also opportunities: the reward for defeating the big event is permanent. To bring one on sooner,
raise what feeds it (grow the colony, install AI cores for Hegemony/Path, expand fuel or high-tech
production) and do not build military structures until your fleet is ready to meet the event fleet.
