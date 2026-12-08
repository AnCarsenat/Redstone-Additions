# Multiblocks

Machines built from several blocks around a **Multiblock Base**. Build the structure, then
right-click the base with the [Wrench](tools.md) to assemble it.

## Getting the bases

| Base | Placed as | Recipe |
| --- | --- | --- |
| Copper Base (tier 1) | waxed copper block | ![Copper Base recipe](images/recipes/ra_multiblock/copper_base.png){ width="200" } |
| Iron Base (tier 2) | iron block | ![Iron Base recipe](images/recipes/ra_multiblock/iron_base.png){ width="200" } |
| Gold Base (tier 3) | gold block | ![Gold Base recipe](images/recipes/ra_multiblock/gold_base.png){ width="200" } |
| Diamond Base (tier 4) | diamond block | ![Diamond Base recipe](images/recipes/ra_multiblock/diamond_base.png){ width="200" } |
| Netherite Base (tier 5) | netherite block | ![Netherite Base recipe](images/recipes/ra_multiblock/netherite_base.png){ width="200" } |

Operators: `/function ra_multiblock:blocks/give_all`.

## Building a machine

1. Place the base for the machine you want (see the table below).
2. Build the rest of the structure around it.
3. Right-click the base with the Wrench. If the structure is complete it assembles; if not, the
   Wrench tells you how far along you are (below).

### When it does not assemble

The Wrench tells you, and only you, which machine of that base's tier your blocks are closest to,
which way it faces and how many of its blocks are in place, then how that machine is built:

```
[Wrench] Not assembled. Closest: Blast Forge, facing north, 19/26 blocks in place.
  A 3x3x3 of nether bricks with the base in the middle of its back face: ...
  [Show missing]
  Or: [Show Rock Metallic Drill]
```

- **[Show missing]** marks every wrong or missing block of that machine with a small glowing ghost
  of the block that goes there, for 30 seconds. A ghost goes away as soon as the right block is in
  its place, and all of them go when the machine assembles or the base is broken. Ghosts glow
  through a wrong block, so you can see which one to replace. Everyone nearby sees them.
- **[Show <machine>]** does the same for another machine of the tier, in the direction where most
  of it is already built, or the way you are looking if none of it is.
- On a bare base the Wrench lists every machine the tier can build, each with its own button.
- The buttons work from your latest Wrench message only and within 32 blocks of the base; an older
  message says so and asks you to right-click the base again.

**Choosing the machine.** Shift+right-click a base with the Wrench to cycle what it builds:
*Any structure* (the default), or one machine of its tier. A base set to one machine checks, counts
and shows only that one, so the Wrench never guesses. The Data Handler shows the same setting as
`target`.

**Goggles.** Wearing the [Goggles](tools.md), an unassembled base shows its name and
`Closest: Blast Forge 19/26` (or `Target: ...` when it is set to one machine), updated as you build.

Breaking any block of an assembled machine takes it apart. The structure is also re-checked
regularly, so a machine whose blocks were changed stops by itself.

There is no on/off switch on an assembled machine: right-clicking it with the Wrench only tells you
it is already assembled. To pause one, use its redstone control (the redstone block described for
each machine below).

| Machine | Base | Does |
| --- | --- | --- |
| [Blast Forge](#blast-forge) | Copper | Smelts and recycles using fuel and heat |
| [Rock Metallic Drill](#rock-metallic-drill) | Copper | Produces Rock in a barrel |

Wear the [Goggles](tools.md) to see an assembled machine's inputs, outputs and status.

## Blast Forge

A 3×3×3 furnace. Seen from above, middle layer, with the **front** at the top:

```text
  brick    OUTPUT    brick         OUTPUT   = barrel: results come out here
  INPUT 1  furnace   INPUT 2       INPUT 1  = barrel: items to smelt
  brick    BASE      brick         INPUT 2  = barrel: fuel
           (lock)                  furnace  = blast furnace
                                   BASE     = Copper Base
                                   (lock)   = optional redstone block: pauses the forge
```

The layers below and above are each a full 3×3 of bricks. Bricks can be nether bricks, red
nether bricks, cracked nether bricks or chiseled nether bricks. The forge can face any of the four
directions.

### Fuel and heat

Fuel in **Input 2** raises the forge's heat. Heat drops slowly over time, and smelting needs heat:
the hotter it is, the faster it works. Fuel is only burned while there is something to smelt.

| Fuel | Heat |
| --- | --- |
| Coal | +50 |
| Charcoal | +40 |
| Coal block | +400 |
| Blaze powder | +500 |
| Blaze rod | +1500 |
| Lava bucket | +5000 |

### What it makes

- **Smelting:** raw iron, gold and copper, iron / gold / copper ores (deepslate too) → ingots;
  ancient debris → netherite scrap; sand and red sand → glass; cobblestone → stone; cobbled
  deepslate → deepslate; and more.
- **Recycling:** iron and gold tools, weapons and armour → their full value in nuggets (an iron
  chestplate gives 72 iron nuggets).

## Rock Metallic Drill

A small copper-tier machine. Side view, drill facing away from you:

```text
  BARREL  BASE      BARREL = input and output
  BARS    STONE     BARS   = iron bars (the drill shaft), under the barrel
                    STONE  = smooth stone, under the Copper Base
```

It puts one **Rock** in the barrel every 2 seconds (40 ticks). A redstone block on the side of the
base opposite the barrel stops it.

---

## Advanced

- The runtime is `ra_lib_multiblock` (assembly, rotation, validation, disassembly, IO helpers);
  the machines are in `ra_multiblock`. Adding a structure: [Multiblock Library](multiblock-library.md).
- An assembled machine is a marker tagged `ra.multiblock` and `ra.multiblock.<id>`, with
  `data.type`, `data.facing`, `data.properties`, `data.inputs`, `data.outputs` and
  `data.controls`; machine state goes in `data.data` and `data.status`. `data.properties` starts
  empty. Machines assembled before v6.0.1 may still carry `enabled` and `speed` keys there; nothing
  reads them.
- Blast Forge heat is the `ra.heat` score on its marker; `ra.mb_timer` paces machines.
- The structure registry and each type's rotated block and IO lists live in
  `storage ra:multiblock types.<id>`; the checks themselves are predicates,
  `ra_lib_multiblock:structure/<id>/<facing>`.
- Bricks are the block tag `#ra_multiblock:blast_forge_bricks`.
- Ghost blocks are `block_display` entities tagged `ra` and `ra.mb_ghost`, with their expiry game
  time in `ra.mb_timer`. The uninstall and the full purge remove them with everything else.
- If a machine will not assemble: use the Wrench's **[Show missing]** first. Check there is
  exactly one base in the middle, the structure matches block for block, and nothing else is
  assembled at the same spot. Operators can also get a text report of the wrong blocks: run `/tag @s add ra.debug`, then
  `/execute positioned <base x y z> run function ra_lib_multiblock:spec/<id>/debug/<facing>`
  (`<id>` is `blast_forge` or `rock_metallic_drill`). While you have the `ra.debug` tag, a machine that falls apart reports the same way.
