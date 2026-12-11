# ChunkSync

**Copy your builds from a survival server to a creative server — chunk by chunk, with one confirm click.**

[繁體中文說明（主要）](README.md)

ChunkSync is a server-side Fabric mod for networks that run a survival and a creative server on the same machine (for example behind Velocity). Players pick chunks in survival, confirm, and a few seconds later those chunks appear in the creative world — so builders can keep designing on a copy of their real base without anything leaking back into survival.

- **Players install nothing.** It is server-side only; vanilla clients work.
- **Only the chunks you pick are touched.** Everything else in the creative world stays as it is.
- **Every dimension:** Overworld, Nether and End chunks go to the same dimension on creative.
- **Everything comes along:** blocks, chest contents, signs, and all entities (mobs, item frames, armor stands…). Players and the ender dragon are never copied.
- **Locks:** protect your creative build with `/sync lock`; other players' syncs skip that chunk.
- **Undo:** creative backs up whatever it is about to replace. An admin can roll the last sync back with `/sync undo`.
- **No lag spikes:** the work is spread over many ticks with a time budget.
- **English and Traditional Chinese:** each player gets messages in their game language.

## For players

1. In **survival**, stand in a chunk you want to copy and type `/sync add`.
   A green wall shows your selection; chunks next to each other merge into one outline. Yellow = the chunk you are standing in. Red = locked on creative by someone else (can't be selected).
2. Repeat for every chunk you want (up to **16 chunks, inside a 4×4 area**).
3. Type `/sync send` and click **[Confirm]**.
4. Go to creative (`/server creative`). Your build is there, at the same coordinates.

| Command | What it does |
|---|---|
| `/sync help` | Step-by-step guide in your language |
| `/sync add` | Add the chunk you are standing in |
| `/sync remove` | Remove the chunk you are standing in |
| `/sync list` | List your selected chunks |
| `/sync clear` | Clear your selection |
| `/sync send` | Check the selection and ask for confirmation |

> ⚠️ Whatever is in the same place on the creative server is **replaced**, mobs included.

### On creative: lock your land

| Command | What it does |
|---|---|
| `/sync lock` | Lock the chunk you stand in; only you can sync into it |
| `/sync unlock` | Remove your lock here |
| `/sync locks` | List your locks and show them for 30 s (blue = yours, red = others') |

- Up to 16 locks per player.
- If someone sends chunks that include your locked ones, those are **skipped**, the rest is applied, and both of you are told.
- Locks only stop syncs. They do not stop anyone from building or breaking in creative.

## For admins

| Server | Command | Who |
|---|---|---|
| survival | `/sync admin send <x1> <z1> <x2> <z2>` | ops / console. Copies a rectangle of chunks by **chunk coordinates** (block ÷ 16), up to 64, and loads them if needed |
| creative | `/sync status` | ops / console. What is running, how many jobs are waiting |
| creative | `/sync undo` | ops / console. Restores what the most recent sync replaced (can be repeated) |
| creative | `/sync admin lock <x> <z>` | Lock a chunk for the server: **nobody** can sync into it (e.g. a lobby) |
| creative | `/sync admin unlock <x> <z>` | Remove anyone's lock. An op standing in the chunk can also use `/sync unlock` |

### Install

1. Both servers: Fabric Loader + Fabric API + the ChunkSync jar for your Minecraft version.
2. Start each once; it writes `config/chunksync.json`. Set `"role": "creative"` on the creative server.
3. Point `queueDir` on **both** servers at the same folder (default `../sync-queue`, i.e. next to the server folders). Both servers must be able to read and write it.

### `config/chunksync.json`

| Key | Default | Meaning |
|---|---|---|
| `role` | `survival` | `survival` or `creative` |
| `queueDir` | `../sync-queue` | Shared folder; relative paths start at the server folder |
| `maxChunks` | `16` | Max chunks per sync |
| `maxSpan` | `4` | Selection must fit in maxSpan × maxSpan chunks |
| `cooldownSeconds` | `60` | Wait time per player between syncs |
| `maxLocksPerPlayer` | `16` | Locks per player on creative |
| `dimensions` | `["*"]` | Dimensions where syncing and locking are allowed. `"*"` = all (Overworld, Nether, End and modded ones), or list some, e.g. `["minecraft:overworld", "minecraft:the_nether"]` |
| `tickBudgetMs` | `15` | Max milliseconds of sync work per tick |
| `keepArchived` | `20` | Applied jobs kept in `archive/` |
| `keepUndo` | `10` | Undo snapshots kept by creative |

### How it works

```
survival: /sync send → [Confirm] → chunks saved to  <queueDir>/pending/<job>.nbt
creative: picks up the job → skips locked chunks → backs up the area → removes old entities → pastes → writes done/<job>.txt
survival: sees done/<job>.txt → tells the player
```

- Each chunk is stored as 16×16×16 vanilla **structure templates** (the structure-block format). Every template carries a `DataVersion`, so a creative server on a **newer** Minecraft upgrades the data with Minecraft's own DataFixer. A survival server newer than creative is refused.
- Files are written as `.tmp` and renamed, so the other server never reads a half-written file. A job interrupted by a shutdown is re-queued on the next start.
- Locks are stored in `<queueDir>/locks.json` (written by creative, read by survival).
- Undo snapshots live in `<creative world>/chunksync-undo/`.

## Supported versions

| Minecraft | Fabric API | Jar |
|---|---|---|
| 26.3 | 0.166.2+26.3 or newer | `chunksync-<version>+mc26.3.jar` |
| 26.4 | 0.169.3+26.4 or newer | `chunksync-<version>+mc26.4.jar` |

## Building

Java 25 is required.

```powershell
.\gradlew.bat build '-Pmc=26.3'
.\gradlew.bat build '-Pmc=26.4'
```

Output: `build/libs/chunksync-<version>+mc<minecraft>.jar`.

**Adding a Minecraft version:** add `versions/<mc>.properties`, copy `src/compat/mc<old>/` to `src/compat/mc<new>/`, build with `-Pmc=<new>` and fix what breaks (usually only `compat/` or `Slices.java` — all Minecraft-internal calls live there, no mixins). Then run `scripts/local-test.ps1` (set the Java and test-server paths as described at the top of the script), which starts two local test servers, syncs a test build, checks the result in creative and tests undo.

## License: open source code, noncommercial use

The source code is public under the **[PolyForm Noncommercial License 1.0.0](LICENSE.md)**.

✅ **You may**
- download and use it for free, on your own servers
- read and modify the code and make your own version
- share the original or your modified version
- use it at schools, clubs and non-profit organisations

❌ **You may not**
- **make money with it** — e.g. sell the mod, bundle it into a paid server plan or service, or use it for paid features

When you share it (modified or not), include [LICENSE.md](LICENSE.md) or the license URL, plus the `Required Notice` line at the top of that file.

> Strictly speaking, a no-commercial-use rule does not meet the OSI definition of "open source", so the precise term is *source-available, noncommercial*.

## 🤖 About AI

The code, test script and documentation of this mod were written mainly by AI (Anthropic's Claude) under L31AM's direction. L31AM chose the features and tested and approved them in game.
