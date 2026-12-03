# Next plans

Status on 2026-12-03: v6.0.3 is released (tag `v6.0.3`, GitHub Release, Modrinth). The v6.0.3
milestone is closed. Everything still open is in the v6.0.4 milestone or has no milestone.

## 0. High priority: Kore follow-ups

Ayfri (Kore's author) fixed most of the Kore issues this pack hit and pushed them to Kore's
master; a release is due soon. Do these first:

1. **Move to the new Kore.** The SNAPSHOT now, the release when it is out
   (`redstone_additions/gradle/libs.versions.toml`, currently `2.28.0-26.3`). Then remove the
   workarounds that are no longer needed:
   - `itemName` / `entityData` crashing in a recipe result;
   - `locationChanged { }` unable to write the `attribute` effect (Soul Speed);
   - `execute { run { } }` putting the generated function in the default namespace;
   - the cast into `generators` (now a public `addGenerator` and `rawResource { }`);
   - `numberProvider { }` now public, `FillOption.REPLACE`, repeated selector filters.
   Strict `koreBuild` must give the same pack (`tools/compare_reference.py` against v6.0.3).
2. **Compare Kore's validation with our PackValidator.** Kore now checks, on by default:
   references to missing functions, `$` lines without `$(var)`, command syntax against the
   target version's command tree, unknown ids; each rule can be an error, a warning or off, and it
   also runs on an external pack (folder or zip). Turn it on, keep our checks that it does not
   cover (item summons without an Item, ungated load messages, 26.3 traps such as a command ending
   in `if function`), and drop the rest. Its command-tree check may catch what minecode missed.
3. **`docs/gotchas.md`:** the two notes Ayfri corrected are fixed (compute hoisting skips `$`
   lines; the invisible block display was our hand-written SNBT).
4. **Ideas back to Kore:** long `execute` chains still go through `raw(...)`. Think about
   extension functions on our side first; send Kore an issue if a general API comes out of it.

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
