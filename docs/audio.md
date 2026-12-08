# Audio

Blocks that make sound on a redstone signal. The **Alarm** sounds while it is powered, the
**Doorbell** chimes once per press, and the **Parrot in a Box** plays any sound you choose while
it is powered.

## Getting them

| Item | Looks like | Recipe |
| --- | --- | --- |
| Alarm | redstone lamp | ![Alarm recipe](images/recipes/ra_audio/alarm.png){ width="220" } |
| Doorbell | polished blackstone button | ![Doorbell recipe](images/recipes/ra_audio/doorbell.png){ width="220" } |
| Parrot in a Box | waxed copper bulb | ![Parrot in a Box recipe](images/recipes/ra_audio/parrot_box.png){ width="220" } |

Operators: `/function ra_audio:items/give_all` (one of each).

The Alarm's and the Doorbell's sounds come from a fixed list in the pack: a block stores which sound it plays as a number,
never a sound id, so nothing typed in chat ever reaches a sound command.

**Who hears it.** Every player within the block's `range`, whatever their *Machine sounds*
preference: an alarm or a doorbell nobody hears is not one. `volume` (10 to 100 %) is how loud it
is; a sound carries 16 blocks on its own, and players further away but still in range hear it at
a quarter of the volume, so the range decides who hears it.

---

## Alarm

A redstone lamp that, **while powered**, plays its sound every `interval` ticks. The lamp lights
while it is powered, so you can see when it is sounding. An alarm that has been quiet for longer
than its interval rings at once when it is switched on.

| Index | Sound | What it is |
| --- | --- | --- |
| 0 | Bell | one stroke of a village bell |
| 1 | Siren | two alternating beeps, four times a second |
| 2 | Klaxon | three low trumpet honks |
| 3 | Beeper | two short high beeps |
| 4 | Alarm clock | four quick bell notes |
| 5 | Toll | one deep bell stroke |
| 6 | Buzzer | a low buzz, five pulses |

Every sound is shorter than the default interval of 20 ticks, so at 20 they follow each other
without a gap. A sound is never cut off: with a shorter interval, the next ring waits for the
sound to end.

| Tool | Does |
| --- | --- |
| Wrench, Shift+RMB | The next sound, played once so you can hear it |
| Goggles | Sound, state (sounding or silent), interval, range, volume |
| Data Handler | `sound` (0–6), `interval` (10–6000 ticks), `range` (1–128 blocks; admins: no limit), `volume` (10–100 %) |

A redstone lamp stays lit for 4 ticks after its power goes, as in vanilla, so an alarm may ring
once more in that time.

---

## Doorbell

A polished blackstone button that plays its chime **once per press**. It is a real button: it
also gives the usual redstone pulse, so it can ring a bell and open a door at the same time.

Place it like a button, on the face of the block you click (top, bottom or side). It needs a full
block face: next to nothing but glass panes, fences, slabs, torches and the like, the placement is
refused and you get the item back. A Doorbell whose block is removed pops off as a button would,
and drops as a Doorbell.

| Index | Chime | What it is |
| --- | --- | --- |
| 0 | Ding-dong | two bell notes, high then low |
| 1 | Westminster | the four notes of the Westminster chime |
| 2 | Chime | two chime notes |
| 3 | Bell | one bell stroke |
| 4 | Buzzer | three short buzzes |
| 5 | Knock | two knocks on a wooden door |

| Tool | Does |
| --- | --- |
| Wrench, Shift+RMB | The next chime, played once |
| Goggles | Chime, range, volume |
| Data Handler | `chime` (0–5), `range` (1–128 blocks; admins: no limit), `volume` (10–100 %) |

---

## Parrot in a Box

A waxed copper bulb that, **while powered**, plays its `sound` every `interval` ticks: any sound
of the game (or of a resource pack), by its id, such as `minecraft:entity.parrot.ambient` (the
default), `minecraft:block.bell.use` or `minecraft:entity.villager.yes`. An id the game does not
know plays nothing. As with the Alarm, everyone within `range` hears it.

It is balanced to be no louder than a vanilla sound: players can set a volume up to 100 % (a
sound at full volume carries 16 blocks), a range up to 32 blocks and one sound a second at most.
Admins have no limits; a volume over 100 % carries 16 blocks per 100 %, as `/playsound` does.

| Tool | Does |
| --- | --- |
| Goggles | Sound, state (playing or silent), interval, range, volume, pitch |
| Data Handler | `sound` (a sound id: letters, digits and `_ . + - : /`, no spaces), `interval` (20–6000 ticks; admins: from 1), `range` (1–32 blocks; admins: no limit), `volume` (10–100 %; admins: 1–10,000 %), `pitch` (50–200 %) |

The bulb's light toggles on each pulse, as a copper bulb does.

---

## Troubleshooting

| What happens | Check |
| --- | --- |
| The Alarm is lit but silent | Are you within its `range`? It rings once per `interval` |
| The Alarm never stops | It sounds while powered: take the power away |
| The Doorbell does not chime | It chimes once per press; a press while it is still down does nothing |
| The Parrot in a Box is silent | Is the sound id right (`minecraft:` and dots, as in `/playsound`)? Are you within its `range`? |
| "A Doorbell needs the full face of a block to sit on" | Place it against a full block, not a pane, fence, slab or torch |

---

## Advanced

### What runs

Every tick, each Alarm, Doorbell and Parrot in a Box gets one block test (broken? powered?
pressed?), nothing else while it is idle. The Parrot in a Box reads `waxed_copper_bulb[powered=true]`. The Alarm reads `redstone_lamp[lit=true]`, the Doorbell
`polished_blackstone_button[powered=true]`: the vanilla block carries the answer, so no redstone
is read.

A sound is a short pattern of notes at tick offsets. While one plays, its block's marker is
tagged `ra.au.playing` and its `ra.au.step` score is `pattern * 64 + tick`; the per-tick look runs
the notes due that tick, and the tag comes off after the last one. An Alarm's `ra.cooldown` score
is the game time of its next ring.

### Data

| Block | Where | What |
| --- | --- | --- |
| Alarm | `data.properties.sound`, `interval`, `range`, `volume` | the settings |
| Doorbell | `data.properties.chime`, `range`, `volume` | the settings |
| Parrot in a Box | `data.properties.sound`, `interval`, `range`, `volume`, `pitch` | the settings |
| both | `data.data.snd` | `{range, vol, min}` of the last sound, the arguments of its notes |
| all | `data.status.*` | what the Goggles show |
