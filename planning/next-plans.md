# Next plans

Status on 2026-12-03: v6.0.3 is released (tag `v6.0.3`, GitHub Release, Modrinth). The v6.0.3
milestone is closed. Everything still open is in the v6.0.4 milestone or has no milestone.

## 1. Start v6.0.4

- Cut `release/6.0.4` off `main` and bump `version` in `redstone_additions/gradle.properties`.
- Open `## [v6.0.4] - Unreleased` in both changelogs (`redstone_additions/CHANGELOG.md`,
  `docs/changelog.md`).
- Start `planning/v6.0.4-progress.md`, same layout as the v6.0.3 one.
- Same flow as v6.0.3: one issue per item, branch off the release branch, PR into it, review,
  merge commit, deploy to DevWorld, close the issue by hand.

## 2. Decisions needed (v6.0.4 milestone)

Each has a design note in `planning/design/`. The note's recommendation is listed; the maintainer
picks or changes it, then the issue becomes a build task.

| Issue | Topic | Recommended in the note |
| --- | --- | --- |
| #42 | Oversized network rebuilds | Option E: split one rebuild across ticks; B and A first as cheap guards |
| #43 | Ender link partner search cost | Option A: a channel number score on each vault, self-indexing |
| #47 | Item and signal network classes | Signal network after #42 lands; item network later |
| #78 | Telling which structure is being built | O1 + O5 + O2 (better wrench message, [Show missing]); O4 if cheap |
| #128 | Sequencer redesign | Option 5: a facing Sequencer lighting a track of iron blocks |
| #99 | Note Sequencer | Waits on #128 (its design follows from option 5) |

Also undecided, no issue yet: should the Water Wheel stop when its network is full?

## 3. Suggested order once decided

1. #42 option B (one call moved): a rebuild can never stop module ticks again. Small, safe.
2. #42 option E (split rebuilds across ticks).
3. #43 option A (channel scores on vaults).
4. #78 (wrench message and [Show missing]).
5. #128, then #99 on top of it.
6. #47 signal network, after #42.

## 4. Quality work carried over from v6.0.3

- Load check on a real 26.3 server before each release: the minecode static check missed the
  `insert_or_drop` load failure. Needs the maintainer's EULA acceptance for the real-server run;
  otherwise read the game log after `/reload`.
- Keep extending `PackValidator.preTwentySixThreeSyntax` whenever a new 26.3 parse trap is found.
- The disabled Fake Player still costs one marker selector per tick (release of old mobs, break);
  remove it once no world holds one.
- Old placement items keep a visible bat until used up (no migration). Nothing to do unless
  players report it.

## 5. Later

- #20: external module "RA: Chemical solutions" (no milestone).
- Dropped, not to revisit: Minecart Speed Setter (#97) and the cart speed upgrade. 26.3 caps
  every cart at 8 blocks a second.
