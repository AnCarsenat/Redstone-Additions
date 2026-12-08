## Signal networks

A **signal network** carries a redstone signal, 1 to 15, over any distance without losing
strength. Unlike dust it never fades, runs up and down as easily as along, and does not connect
to anything beside it.

| Block | Does |
| --- | --- |
| **Signal Cable** | Connects signal blocks. Holds nothing |
| **Signal Writer** | Puts the redstone level reaching it on its network |
| **Signal Reader** | Gives out its network's level as redstone, from the block itself |

Signal Cables, Writers and Readers that touch form one network, like pipes or wires. A signal
network never joins a pipe, a wire or an Item Pipe beside it.

### How a signal travels

- A **Writer** with a redstone signal reaching it (dust, a lever, a repeater, a redstone block...)
  writes that level on its network. It writes it again every tick the signal stays on.
- A written signal stays on the network for the Writer's **duration**, counted from the last time
  it was written: 20 ticks (one second) by default. So a held lever keeps the signal on as long as
  it is held, plus the duration; a one-tick button press lasts the duration.
- With several Writers on one network, the **strongest** live signal wins. When it ends, the next
  strongest one still live takes over.
- Every **Reader** on the network gives out that level, 0 to 15, the tick after it was written: dust
  next to it carries exactly that level, a comparator behind it reads it. With no live signal it
  gives 0.

The duration is set with the [Data Handler](tools.md) (1 to 1200 ticks; admins have no limit), or
stepped with **Shift+right-click with the [Wrench](tools.md)**: 2, 5, 10, 20, 40, 100, 200, 600
and 1200 ticks. A value an admin set outside that range is kept by the Wrench.

!!! tip "A latch"
    Dust run from a Reader back into a Writer on the same network keeps the signal on for ever,
    as a vanilla loop would. A Reader placed right next to a Writer does not.

The Goggles show:

- Cable: the network's signal and number;
- Writer: the level it is writing, the ticks left, its duration and its network;
- Reader: its output and its network.

Only loaded Writers count: a Writer in an unloaded chunk writes nothing, and its signal has
ended by the time it loads again if its duration has passed.
