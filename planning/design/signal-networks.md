# Signal networks (unreleased)

Moved out of Transport Networks in 6.0.4 (#242): not useful enough to ship. The code is the
`ra.modules.signal` module (`ra_signal` functions; items keep their `ra_wires` ids), built only
with `./gradlew koreBuild -Pra.unreleased` (or `koreRun -Pworld -Pra.unreleased`). The default
build and the Modrinth release leave it out. Recipe images stay in
`docs/images/recipes/ra_wires/signal_*.png`.

Below: the user docs and changelog entry as they were, to restore if the module ships.

## Changelog entry (was in 6.0.4 Added)

- **Signal networks** (#47). Three new Transport Networks blocks carry a redstone signal, 1 to 15,
  over any distance without fading: the **Signal Cable** (copper and redstone, 8 at a time), the
  **Signal Writer** (built round a repeater) and the **Signal Reader** (round a comparator and a
  target). A Writer puts the redstone level reaching it on its network; every Reader on the network
  gives that level out from the block itself, exactly, for dust or a comparator. A written signal
  stays on the network for the Writer's *duration* after the Writer last saw it: 20 ticks by
  default, 1 to 1200 for players (Data Handler, or Shift+right-click with the Wrench to step it),
  no limit for admins. With several Writers the strongest live signal wins. Signal blocks never
  join a pipe, a wire or an Item Pipe beside them. The Writer and the Reader face you when placed,
  like a dispenser: the Writer reads redstone on that face only, and a red plate and arrows on the
  block show the way the signal goes (#227). The Goggles show each block's signal, network and
  facing. See [Signal networks](transport-networks.md#signal-networks).

## User guide (was in transport-networks.md)

## Signal networks

A **signal network** carries a redstone signal, 1 to 15, over any distance without losing
strength. Unlike dust it never fades, runs up and down as easily as along, and does not connect
to anything beside it.

| Block | Does |
| --- | --- |
| **Signal Cable** | Connects signal blocks. Holds nothing |
| **Signal Writer** | Puts the redstone level reaching its front face on its network |
| **Signal Reader** | Gives out its network's level as redstone, from the block itself |

Signal Cables, Writers and Readers that touch form one network, like pipes or wires. A signal
network never joins a pipe, a wire or an Item Pipe beside it.

**Which way they face.** A Writer or a Reader is placed facing you, like a dispenser: the face you
look at when you place it is its **redstone face**, marked with a red plate. Arrows on the four
faces around it show which way the signal goes: into the block on a Writer, out of it on a
Reader. A Writer reads redstone on its redstone face only, so power next to its other faces does
nothing. A Reader is a target block, which powers every side in vanilla: its arrows show the face
to wire from, but dust on any side gets the level.

### How a signal travels

- A **Writer** with a redstone signal reaching its redstone face (dust, a lever, a repeater, a
  redstone block...) writes that level on its network. It writes it again every tick the signal stays on.
- A written signal stays on the network for the Writer's **duration**, counted from the last time
  it was written: 20 ticks (one second) by default. So a held lever keeps the signal on as long as
  it is held, plus the duration; a one-tick button press lasts the duration.
- With several Writers on one network, the **strongest** live signal wins. When it ends, the next
  strongest one still live takes over.
- Every **Reader** on the network gives out that level, 0 to 15, in the same tick: dust next to it
  carries exactly that level, a comparator behind it reads it. With no live signal it
  gives 0.

The duration is set with the [Data Handler](tools.md) (1 to 1200 ticks; admins have no limit), or
stepped with **Shift+right-click with the [Wrench](tools.md)**: 2, 5, 10, 20, 40, 100, 200, 600
and 1200 ticks. A value an admin set outside that range is kept by the Wrench.

!!! tip "A latch"
    Dust run from a Reader back into a Writer on the same network keeps the signal on for ever,
    as a vanilla loop would. A Reader placed right next to a Writer does not.

The Goggles show:

- Cable: the network's signal and number;
- Writer: the level it is writing, the ticks left, its duration, its network and its input face;
- Reader: its output, its network and its output face.

Only loaded Writers count: a Writer in an unloaded chunk writes nothing, and its signal has
ended by the time it loads again if its duration has passed.

## Technical note (was in transport-networks.md)

- **Signal networks** are the `signal` class: a Writer's level and expiry live on its own block,
  not on the network, so a split or a merge carries nothing over; Readers work out their level
  from the live Writers on their network each tick a signal is live. With no live signal, signal
  networks cost nothing per tick beyond one input test per Writer.

