# Bounties: when and how they pay (vanilla code, PersonBountyIntel / SystemBountyIntel)

## Named (person) bounties
- Paid the moment the battle ends, straight into your credits; you do not need to dock anywhere or visit the issuer.
- Condition: you took part and the target's original flagship (with the named captain) was destroyed or disabled.
  If the captain moved to another ship, killing the fleet does not count.
- The full amount is paid even if allies did most of the work.
- Relations do not matter: the code pays and raises your reputation with the issuer regardless of how they see you
  (willPay/willRepIncrease always return true). A hostile issuer still pays.
- "Completed"/ended bounty intel means it was already resolved; killing the target later pays nothing.

## System bounties (a faction pays for hostile fleets near its market)
- Paid per battle, per destroyed/disabled enemy ship, scaled by the fleet points destroyed and by your involvement
  fraction (share of the fight you did).
- Only fleets hostile to the issuing market's faction count, and the battle must be near that market's system.
- Each payment also raises reputation with the issuer.

## Mission bounties from contacts and bars (hub missions, e.g. ucb, mcb, psb, nex_msb)
- Reward is shown in the mission text (state intel / missionOffers fields); usually paid on completion without
  returning, unless the mission text says to return to the giver.
