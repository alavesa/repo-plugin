# REPO

Paper 26.3 plugin (Java 25).

- Every player's body is replaced by `plugins/REPO/models/player.bbmodel`, drawn by display entities from a resource pack the plugin builds and hosts itself.
- Chat is read out loud by the phoneme text-to-speech voice SCP-049 and SCP-079 use, to the players within 10 blocks, quieter the further away they are.
- Survival and adventure players can only walk (no sprinting, no jumping). Creative players can do both.

## The model

On the first start the plugin writes a default model to `plugins/REPO/models/player.bbmodel`. Edit it in Blockbench (5.x; 4.x files work too, see `model.animation-sign-mode`), save, run `/repo reload`. The pack is rebuilt and resent to everybody.

The model needs four animations, named exactly:

| animation  | plays                                     | loops | keyframes                                    |
|------------|-------------------------------------------|-------|----------------------------------------------|
| `idle`     | while the player is not walking           | yes   | anything                                     |
| `walk`     | while the player walks (speed follows how fast they move) | yes | anything                          |
| `speak`    | while the player's voice is playing       | yes   | the mouth bone only: moving up and down      |
| `interact` | once, when the player interacts           | no    | the swinging arm only                        |

`speak` and `interact` are layered on top of idle / walk: they override only the bones they have keyframes for (fading in and out), so a player can walk and speak at the same time. Keep them to the bones that should move, otherwise they take those bones away from idle / walk.

A bone called `head` follows where the player looks (pitch, and the turn against the body). Every other bone name is free. The texture must be embedded in the project. Front = Blockbench north (`model.front`), 16 px per block, `model.scale` 0.9375 turns a 32 px tall model into a 1.8 block player.

If the model is missing or lacks an animation nothing is substituted: the console says what is wrong, and players keep their own bodies until `/repo reload` loads a good model.

`tools/gen_player_model.py` regenerates the default model.

## Voice

The phoneme sounds and the CMU dictionary are the ones in SCP-049 / SCP-079 (`tools/gen_voice.py`). A chat message is spoken phoneme by phoneme; each listener within `tts.range` hears each phoneme as a sound a couple of blocks away in the direction of the speaker, at the volume `tts.reference-distance / distance` (full volume closer than the reference distance, fading to 0 at the range). The speak animation runs while the voice does and pauses between sentences.

## Walk only

The client decides whether it sprints and jumps, so the server takes away what the client asks for: jump strength gets a -100% modifier, and the food level is held at 6 because the client will not sprint with 6 or less. That has side effects, all inherent to the method: the hunger bar sits at three drumsticks, eating does nothing, and vanilla health regeneration stops, so the plugin heals 1 health every `movement.regen-ticks` (160 = 8 s) instead. A player's real food level is put back when they are free again.

Players cannot climb a full block without jumping; slabs and stairs still work.

## Other notes

- The pack is required (`resource-pack.required`): the model and the voice are in it.
- The vanilla body is made invisible (`Player#setInvisible`), so armour is not drawn; the held item is still drawn at the vanilla hand position.
- You do not see your own model (`render.own-model-visible`): in first person its head would be in front of the camera.
- Commands: `/repo reload`, `/repo status`, `/repo say <player> <text>` (speaks a line as that player, for testing).

## Build

```
JAVA_HOME=/usr/local/opt/openjdk/libexec/openjdk.jdk/Contents/Home ./gradlew build   # build/libs/REPO-1.0.0.jar
```
