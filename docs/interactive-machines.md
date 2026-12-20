# Interactive Machines

Machines for everyday automation: break and place blocks, move and sort items, endless water,
lava and powder snow, item magnets, mob-proof torches, message blocks, elevators, a trash can
and a fan.

## Getting them

| Block | Looks like | Recipe |
| --- | --- | --- |
| Block Breaker | dispenser | ![Block Breaker recipe](images/recipes/ra_interactive/block_breaker.png){ width="220" } |
| Block Placer | dispenser | ![Block Placer recipe](images/recipes/ra_interactive/block_placer.png){ width="220" } |
| Item Pipe | dispenser | ![Item Pipe recipe](images/recipes/ra_interactive/item_pipe.png){ width="220" } |
| Item Mover | observer | ![Item Mover recipe](images/recipes/ra_interactive/item_mover.png){ width="220" } |
| Spitter | dropper | ![Spitter recipe](images/recipes/ra_interactive/spitter.png){ width="220" } |
| Infinite Water Cauldron | cauldron | ![Infinite Water Cauldron recipe](images/recipes/ra_interactive/infinite_water_cauldron.png){ width="220" } |
| Infinite Lava Cauldron | cauldron | ![Infinite Lava Cauldron recipe](images/recipes/ra_interactive/infinite_lava_cauldron.png){ width="220" } |
| Infinite Snow Cauldron | cauldron | ![Infinite Snow Cauldron recipe](images/recipes/ra_interactive/infinite_snow_cauldron.png){ width="220" } |
| Magic Crate | barrel | ![Magic Crate recipe](images/recipes/ra_interactive/magic_crate.png){ width="220" } |
| Big Torch | a tall torch | ![Big Torch recipe](images/recipes/ra_interactive/big_torch.png){ width="220" } |
| Message Block | note block | ![Message Block recipe](images/recipes/ra_interactive/message_block.png){ width="220" } |
| Elevator | white wool | ![Elevator recipe](images/recipes/ra_interactive/elevator.png){ width="220" } |
| Trash Can | barrel | ![Trash Can recipe](images/recipes/ra_interactive/trash_can.png){ width="220" } |
| Fan | dropper | ![Fan recipe](images/recipes/ra_interactive/fan.png){ width="220" } |

Operators: `/function ra_interactive:items/give_all`.

!!! note "The Breeder moved"
    The Breeder is now part of [Farming](farming.md). Breeders already placed keep working, and
    its recipe and ids are unchanged.

## At a glance

| Block | Needs redstone? | Does |
| --- | --- | --- |
| Block Breaker | on each pulse | Breaks the block in front of it; the block drops as an item |
| Block Placer | on each pulse | Places a block from its inventory in front, the way a player would |
| Item Pipe | no | Carries items forward from container to container, and can sort them |
| Item Mover | no | Moves items from the container behind it to the container in front |
| Spitter | no | Throws its items out of its face as dropped items |
| Infinite Cauldrons | no | Always full of water, lava or powder snow |
| Magic Crate | no | Pulls dropped items within range into itself |
| Big Torch | no | Lights the area and removes hostile mobs that spawn nearby |
| Message Block | when it gets powered | Sends a chat message to nearby players |
| Elevator | no | Jump on it to go up, sneak to go down, to the next Elevator in the column |
| Trash Can | no | Destroys every item put into it or dropped on it |
| Fan | while powered | Pushes items, mobs and players along its face, up to `range` blocks away |

"Front" is the direction the block faces when you place it.

## Block Breaker and Block Placer

- Face them at the spot to work on and give them a redstone pulse: each pulse breaks or places
  one block, like a dispenser fires once per pulse. Holding the power does nothing more; use a
  clock for a steady rate.
- The Block Breaker cannot break unbreakable blocks such as bedrock.
- The Block Placer is a dispenser that places its blocks instead of dropping them, picking a
  stack the way a dispenser does. The block is placed as a player would place it: facing out of
  the placer (stairs, logs, pistons, observers), with its data (a shulker box keeps its contents,
  a banner its pattern, a head its skin) and its own sound. An item that is not a block stays in
  the placer.
- Stacks inside a Block Placer carry a "place as a block" mark (the `dispense_behavior`
  component). It comes off when the stack reaches a player's inventory or the placer is broken.
  A stack a hopper, Item Pipe or Item Mover pulls out of a placer keeps it until a player picks it up: until then it only
  stacks with marked stacks, and an ordinary dispenser places it.

## Item Pipe

Pipes move items forward from one container (or pipe) to the next, a whole stack at a time when
there is room, every 4 ticks. When the next container is full, items wait in the pipe — nothing
is dropped.

**Sorting:** a pipe can have a **filter**. Items matching it are pushed into a container at one
of the pipe's four sides instead of continuing forward (never back into the container feeding
it); everything else carries on.

1. Shift + right-click the pipe with the [Data Handler](tools.md).
2. On the `filter_item` row, hold the item to sort and press **[Hand]** (or type an item
   id with **[Modify]**).
3. **[Clear]** on the same row removes the filter.

**Inverted filter:** toggle the pipe's `invert` setting (off by default) and the filter works the
other way round: items that do **not** match go to the side, and the filtered item carries on
forward. Without a filter, `invert` does nothing.

Wear the [Goggles](tools.md) to see each pipe's filter (and *Mode: Inverted* when it is), with the
filter item floating above it. The item preview can be turned off for the whole server under
Server Settings › General › **Goggles** › *Filter previews*, and each player can stop asking for it
with *Show filter previews* in their own settings. The label is shared, so a pipe still draws the
item while another Goggles wearer near it wants previews (see [Goggles](tools.md#goggles)).

## Item Mover

Place it with its back against the source container and its face against the destination. It
moves items across continuously, checking the destination has room first.

## Spitter

Put items in it; every 4 ticks it throws the first stack out of its face as a dropped item. No
redstone needed.

## Infinite Cauldrons

Use them like normal cauldrons: fill buckets from them as often as you like. The water and snow
versions stay at full level, the lava version stays full of lava.

## Magic Crate

A barrel that pulls dropped items into itself.

| Setting | Default | Range | Meaning |
| --- | --- | --- | --- |
| `radius` | 8 | 5–24 (admins: no limit) | How far it reaches, in blocks |
| `cooldown` | 20 | 10–1200 (admins: down to 1) | Ticks between pulls |

It takes up to eight items (whole stacks, enchantments and names kept) per pull, and stops when it
has no empty slot left — the Goggles then show `Full`. Breaking it drops everything inside.

## Big Torch

A torch one block tall that lights its area (light level 14) and stops hostile mobs from
**spawning** near it: any hostile mob that appears within `radius` blocks is removed — dropped out
of the world, so it leaves no loot or experience. Mobs that **walk in** from outside are left alone.

| Setting | Default | Range |
| --- | --- | --- |
| `radius` | 16 | 1–100 (admins: no limit) |

## Message Block

When it gets powered, it sends its message to the players picked by its selector.

| Setting | Default |
| --- | --- |
| `message_block` (the text) | `Hello World!` |
| `entity_selector` (who reads it) | `@a[distance=..16]` |

Anyone can change the text: it is shown exactly as typed, quotes and braces included. Rich text
(colours, clickable links) is a compound only an operator can write, with the Creative Data
Handler or `/data`; the Clipboard does not paste one for players without server-settings access.
The selector is admin-only unless *Players may edit entity selectors and tags* is on (Sensors
settings page).

A block without a selector sends to the players within its `range` (1–128 blocks; admins: no
limit).

## Elevator

Put Elevators in a column, one per floor, and stand on one: **jump** to go up to the next
Elevator above, **sneak** to go down to the next one below. You land on top of it, looking the
same way. One craft gives two.

| Setting | Default | Range | Meaning |
| --- | --- | --- | --- |
| `range` | 16 | 2–128 (admins: no limit) | How far the next Elevator may be, in blocks |

- The next Elevator must be straight above or below, in the same column, within `range`.
- It needs room: the two blocks on top of it must be air. Otherwise nothing happens (a low note
  plays), and an Elevator further on is not tried: the ride only ever goes one floor.
- Pressing sneak moves you once; holding it does not keep going down. Holding jump takes you up
  one floor per landing.
- The teleport sound and particles follow your block sound and particle settings.

## Trash Can

A barrel that destroys whatever enters it, at once:

- items you put in by hand (open it like a barrel);
- items a hopper, an [Item Pipe](#item-pipe) or an [Item Mover](#item-mover) pushes into it;
- dropped items that land on top of it, including the item of a block broken right above it.

It has no settings. Breaking it gives back the Trash Can, never what went into it. Do not put a
hopper **under** it: a hopper above can fill it and the one below empty it in the same moment,
before it clears.

## Fan

Place it like a dispenser: its face points back at you (up when you look down on it, down when
you look up), and that is the way the wind blows. Then power it. While it has a signal, everything in the `range`
blocks in front of its face is pushed away from it: dropped items, mobs and players. A Conveyor
with a reach.

| Setting | Default | Range | Meaning |
| --- | --- | --- | --- |
| `range` | 8 | 1–24 (admins: no limit) | How many blocks in front of its face it reaches |
| `strength` | 2 | 1–5 (admins: up to 200) | How fast it pushes: 1 block a second per step |

- Items and mobs are brought up to the Fan's speed along its direction and keep any speed they
  already had beyond it; sideways and falling are not touched.
- Players are moved a small step every tick and never into a wall: a step that would put your
  feet or head inside a solid block is not taken. An upward Fan lifts you with Levitation, which
  ends a moment after you leave its column. Spectators, players riding something or gliding with
  an elytra, and creative players who are flying are not pushed, nor a player a Conveyor already
  moved that tick.
- Armor stands, paintings, item frames, displays, interactions and other fixed entities stay put
  (`#ra_interactive:fan_unmoved`), and so does everything the pack itself placed (tagged `ra`).
- A wind puff leaves the face for the players with block particles on.
- It is a dropper underneath; leave it empty, or it drops its items when powered.

## Changing settings

Every setting above is edited with the [Data Handler](tools.md): Shift + right-click the block,
then change the row. The [Goggles](tools.md) show the current values.

---

## Advanced

- **Physical blocks.** The Block Breaker and Block Placer are real dispensers. The Breaker acts
  on the rising edge of `dispenser[triggered=true]`; the Placer is fired by the game itself, its
  stacks carrying `minecraft:dispense_behavior` `[{type:"minecraft:place_block"}]`. The Big Torch is an end rod (the light source) wearing an
  enlarged torch display; the Magic Crate and the Trash Can are plain barrels.
- **Big Torch.** Sweeps every 10 ticks. It remembers every hostile mob in a band reaching 16
  blocks past the radius; a mob inside the radius that it never saw there is removed. Mobs are
  teleported far below the world instead of killed. Values above 256 (the admin ceiling) are written back as 256. The
  mob list is the entity type tag `#ra_interactive:spawn_blocked`.
- **Magic Crate.** Skips items with a permanent pickup delay. The radius is capped at 64 (the
  admin ceiling) when used, since an unlimited radius would be a world-wide entity scan; the
  players' 20 is checked when the radius is written, so an admin's larger radius stays.
- **Elevator.** Driven from the player, not the block: each tick only the players who jumped
  (`minecraft.jump` statistic, `ra.elev.jump`) or sneaked (`minecraft.sneak_time`, `ra.elev.sneak`)
  since the last one are looked at, and both scores are zeroed as they are read, so the cost does
  not grow with the number of Elevators. For those players, an Elevator is the marker right under
  their feet in their own block column. A sneak rides only when the player was not sneaking the
  tick before (`ra.elev.sn`, game time). The next floor is the nearest Elevator marker in a
  `dx=0,dz=0` box above or below, not a block scan. 6 ticks between rides (`ra.elev.cd`).
- **Trash Can.** A barrel, emptied every tick it has a first item (`data remove block ~ ~ ~ Items`),
  and it kills the item entities in the one block above it (`dx=0`), except items with a permanent
  pickup delay (display items). It ticks after the Item Pipe and the Item Mover, so what they push
  in is gone within the same tick. Both tests cost next to nothing when it is empty.
- **Fan.** A real dropper, so `dropper[triggered=true]` says whether it is powered; an unpowered
  Fan costs one block-state test every other tick. That test tags the powered Fans' markers
  (`ra.fan.powered`) and counts them (`#fan.on`); while the count is above 0, each powered Fan
  reads its two properties and runs two box selectors (`dx`/`dy`/`dz` over the `range` blocks in
  front) every tick. With none powered, the per-tick cost is one score test. Mobs and items have
  their `Motion` along the axis raised to 0.05 × `strength` blocks per tick. Players cannot have
  `Motion` written and 26.3 has no command that gives a player velocity (the `apply_impulse` and
  `explode` enchantment effects only run from an enchanted item the player carries; a wind charge
  is one burst that also flips levers and doors), so a player is moved by a relative `tp` of
  0.05 × `strength` blocks every tick (a relative teleport keeps their own velocity), after
  checking the blocks their front edge would enter at feet and head height against
  `#ra_lib:ray_passable`. Up, Levitation (amplifier `strength` − 1) refreshed every tick; players
  tagged `ra.fan.lifted` whose `ra.fan.lift` game time has passed lose it. The wind puff stays
  every other tick.
- **Item Pipe.** The filter is `data.properties.filter_item` (an item id, empty = none);
  `data.properties.invert` (`1b`) sends non-matching stacks to the side instead. Pipes
  built when filters were item frames are converted on load; the frames are left in place.
- **Properties** live in each block marker's `data.properties`; machines pace themselves with the
  `ra.cooldown` score.
