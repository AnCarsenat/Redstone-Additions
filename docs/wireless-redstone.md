# Wireless Redstone

Send a redstone signal anywhere without wires. An **Emitter** broadcasts on a named channel, every
**Receiver** on the same channel turns on, and the **Redstone Remote** pulses receivers from your
hand. The **Analog Emitter** and **Analog Receiver** carry the signal strength (0 to 15) as well,
and a **Pager** in your inventory tells you when its channel turns on.

## Getting them

| Item | Recipe |
| --- | --- |
| Wireless Emitter | ![Wireless Emitter recipe](images/recipes/ra_wireless/emitter.png){ width="240" } |
| Wireless Receiver | ![Wireless Receiver recipe](images/recipes/ra_wireless/receiver.png){ width="240" } |
| Analog Emitter | ![Analog Emitter recipe](images/recipes/ra_wireless/analog_emitter.png){ width="240" } |
| Analog Receiver | ![Analog Receiver recipe](images/recipes/ra_wireless/analog_receiver.png){ width="240" } |
| Redstone Remote | ![Redstone Remote recipe](images/recipes/ra_wireless/remote.png){ width="240" } |
| Pager | ![Pager recipe](images/recipes/ra_wireless/pager.png){ width="240" } |

Operators: `/function ra_wireless:items/give_all`, or `/function ra_wireless:tools/remote/give`
and `/function ra_wireless:tools/pager/give` for the Remote or the Pager alone.

## Using them

1. Place an Emitter and a Receiver. Both start on the channel `default`.
2. To use another channel, set the same name on both with the [Data Handler](tools.md) (for
   example `main`). Channels are text and must match exactly.
3. Put **iron blocks** next to the Receiver (anywhere in the 3×3×3 cube around it). They become
   **redstone blocks** while it is on.
4. Power the Emitter. Every Receiver on its channel turns on, and stays on while any Emitter on
   that channel is powered.

### Switching a block off

Neither block has an off switch. An Emitter transmits while it is powered: to stop it, cut its
redstone input or give it a channel no Receiver listens on. A Receiver follows its channel: to keep
one off, give it a channel nothing transmits on, or remove the iron blocks around it.

### Analog: carrying a signal strength

The Analog Emitter and Analog Receiver use channels the same way, and share them with the plain
blocks.

1. Place an Analog Emitter and an Analog Receiver on the same channel.
2. Read the level with a **comparator** facing away from the Analog Receiver: it gives exactly the
   channel's level. Or put **target blocks** next to the receiver (anywhere in the 3×3×3 cube
   around it): each one gives off the channel's level, so dust beside it carries that strength.
   Iron blocks in the cube turn into redstone blocks while the level is above 0.
3. Power the Analog Emitter. It sends the strongest signal reaching it, from any side: dust at
   strength 9 sends 9, a repeater or comparator pointing into it sends 15.

| On one channel | The level |
| --- | --- |
| Several Analog Emitters | the strongest of them |
| A powered Wireless Emitter | 15 |
| Nothing powered | 0 |

A plain Wireless Receiver turns on while an Analog Emitter on its channel sends 1 or more.

**The Analog Receiver is a locked barrel.** A comparator reads it like any container, because it
holds the right number of marker sticks for its level. It cannot be opened, and a hopper that
could take from it is broken off as soon as it is placed: one under it, one above it pointing
down, or one beside it pointing in. Breaking the receiver gives back only the receiver.

The level travels only when an emitter's signal changes, so a channel that stays the same costs
nothing. Every two seconds each Analog Receiver checks its channel again, which picks up a channel
changed with the Data Handler and target blocks placed next to it since.

### The Redstone Remote

| Action | Does |
| --- | --- |
| Right-click | Pulses every Receiver on the Remote's channel for 4 ticks |
| Sneak + right-click | Opens an **Input Form** book: write the channel on page 1 and close it. Drop the book to cancel |

The Remote tells you its channel in chat each time you use it. Setting the channel needs no
permissions, so it works in survival.

### The Pager

Carry a Pager anywhere in your inventory or in your offhand. When its channel turns on, you get a
title on screen, a line in chat and a chime (the chime follows your *Machine sounds* setting).

| Action | Does |
| --- | --- |
| Right-click | Says which channel the Pager listens on |
| Sneak + right-click | Opens an **Input Form** book: write the channel on page 1 and close it. Drop the book to cancel |

A channel turns on when the first emitter on it starts sending: a Wireless Emitter being powered,
or an Analog Emitter going from 0 to 1 or more while nothing else on the channel sends. A second
emitter joining a channel that is already on does not page again. The Remote's pulses do not page.

A Pager channel may use letters, digits, spaces and `_ . + - : / #`, the same characters the Data
Handler allows for an emitter's channel. Nothing is checked while channels stay as they are: the
Pagers are only looked for on the tick a channel turns on.

## Troubleshooting

| Problem | Check |
| --- | --- |
| Receiver never turns on | The channel names are identical, the Emitter is powered, and there are iron blocks next to the Receiver |
| Receiver stays on | Another Emitter on the same channel is still powered |
| Analog Receiver shows 15 | A plain Wireless Emitter on the channel is powered: it counts as 15 |
| Analog level not on the dust | Use a comparator facing away from the receiver, or dust touching a **target block** next to it |
| My hopper broke next to the receiver | Hoppers that could take from it are not allowed; feed it nothing, it needs no items |
| Remote does nothing | Its channel matches the Receiver's exactly |
| Pager stays silent | Its channel matches the emitter's exactly, capitals included, and the channel was off before (another powered emitter on it means it is already on) |

---

## Advanced

- Properties on the markers: `data.properties.channel` (string, default `"default"`). Emitters
  and Receivers placed before v6.0.1 may still carry an `enabled` key; nothing reads it.
- The Remote's and the Pager's channel is stored on the item: `custom_data.ra.channel`
  (`ra:{remote:1b}` / `ra:{pager:1b}`).
- An Emitter reads its power with `ra_lib:redstone/detect`; while powered it carries
  the tag `ra.transmitting`. A Receiver scans transmitters for an exact channel match and tags
  itself `ra.receiving`.
- Remote pulses use `ra.pulsing` and the `ra.pulse_timer` score on the Receiver.
- Analog blocks keep their level in the `ra.wl.level` score and `data.status.level`. A channel's
  level is not stored anywhere: when an emitter's own level changes (an Analog Emitter's input, a
  Wireless Emitter turning on or off, or either being broken), `ra_wireless:channel/changed` asks
  the other emitters on the channel for their levels and pushes the strongest to the Analog
  Receivers on it. Channels are compared as values, never pasted into a command.
- An Analog Receiver works its level out from scratch when placed and every 40 ticks
  (`ra.wl.synced`), and rewrites its target blocks and its barrel then.
- The barrel holds ceil(27 (level - 1) / 14) sticks for a level (at least one, none for 0), each
  with `max_stack_size` 1 and `custom_data {ra:{analog_receiver_fill:1b}}`, so a comparator gives
  floor(1 + 14 n / 27) = the level. It is locked with `lock` = a barrier carrying custom data no
  item has. Every tick, each receiver tests its six neighbours for a hopper that could reach it
  and breaks it with `setblock … destroy` (so it drops with its contents). A hopper minecart under
  it is not caught; the resync puts the right sticks back. On break, the sticks the barrel dropped
  within 3 blocks are removed.
- On the tick a channel turns on, `ra_wireless:channel/page` checks the emitter's channel with
  `ra_lib:safe/guard` (format NAME) and pastes it, quoted, into one item predicate per slot group:
  `execute as @a if items entity @s container.* *[minecraft:custom_data~{ra:{pager:1b,channel:"…"}}]`,
  then `weapon.offhand`. Matching players are tagged `ra.pager.paged` for the alert.
