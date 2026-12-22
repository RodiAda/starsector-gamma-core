# Command tab (mods) and AoTD Theory of Toolbox economy

Hand-written from the mods' code (AoTD Theory of Toolbox 2.0.2, Vaults of Knowledge 6.0.1, Seats of Power 3.3.1,
Terraforming & Station Construction 11.0.0). Data for all of this: world.aotdEconomy, state.systemStructures,
world.aotdResearch, world.aotdSeatsOfPower, colony terraforming.

## Tabs
- Domain [1] (Theory of Toolbox):
  - Star Systems & Colonies: per system, structure slots and system structures (comm relay, nav buoy, sensor array,
    stellar mirror/shade, APC, Scavenger Enclave, gate, plus VoK megastructures). Build in a free slot, or upgrade a
    makeshift structure to its Domain version. Slots: natural capacity of the system plus research
    (Orbital Configuration Theory: +1) and structures that add capacity.
  - Warehouses: what is stored where (also in world.storage).
  - Commodity Data: per commodity, your faction's production and demand by month (history), and where it goes.
  - Shipping & Convoys: trade contracts (active ones and offers from other factions' merchants) and trade fleets.
  - Production Lines: choose a recipe per industry (what an industry produces and consumes); world.aotdEconomy.productionLines.
- Income [2]: monthly income/expenses (world.finances).
- Faction [3] (Seats of Power): faction level, capital, policies (world.aotdSeatsOfPower).
- Military & Templates [4] (Seats of Power): fleet templates for your faction's patrols/defense fleets.
- Research & Production [5] (Vaults of Knowledge): research tree (world.aotdResearch), megastructures, special production.
- Terraforming [6] (Terraforming & Station Construction): per colony projects (colony terraforming in state).

## How the economy works with Theory of Toolbox
- Every colony has a net production per commodity (supply minus demand, in economy units).
- Surplus first goes to your own colonies that lack it (internal trade, "sentToOwnColonies"/"receivedFromOwnColonies").
- Then active trade contracts take their monthly amounts from what is left ("exportedByContract").
- The rest is sold outside for export income ("soldOutside"). Shortages stay shortages.
- An isolated colony (no trade link to the outside) only trades inside its own star system; a "Colony Supply"
  contract then ships what it still lacks from your other production, paying transport as a share of base value
  for what is actually delivered.
- Trade contracts with other factions: a merchant asks for N units/month of some commodities at a share of base
  price, for a duration, often with rewards (blueprints, AI cores, special items, reputation). Missing months
  beyond allowedMissedMonths, or cancelling, can carry a penalty. Offers refresh periodically.

## Spaceframe Modules (aotd_spaceframe_modules)
- Material for all system structures (relay/buoy/array, mirrors, gates) and VoK megastructures. Not carried in cargo:
  a structure's construction contract takes them each month from your faction's production capacity (the surplus
  above), split across monthly installments; construction pauses while it is not delivered.
- Produced by the Spaceframe Foundry industry (also makes Frontier Development Kits). Needs VoK research
  Orbital Assembly (needs Hull Manufacture and Antimatter Production; 12 Research Databanks, 90 days).
  Consumes Metals (exactly colony size) and Organics; output drops with input shortages.
- So with no Spaceframe Foundry, Spaceframe Modules production is 0 and no structure can progress past its credits.
  Check world.aotdEconomy.factionProduction for "Spaceframe Modules".
- Costs (aotd_stable_structures.csv): makeshift relay/buoy/array 20,000¢ + 80 modules, 40 days; Domain relay
  1,000,000¢ + 900; Domain sensor array 900,000¢ + 750; Domain nav buoy 750,000¢ + 800; stellar mirror or shade
  300,000¢ + 600; APC 650,000¢ + 390; Scavenger Enclave 850,000¢ + 1200; inactive gate 5,000,000¢ + 10,000.
