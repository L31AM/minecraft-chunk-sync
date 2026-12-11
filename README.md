# ChunkSync

**把 survival 的建築一個區塊(chunk)一個區塊(chunk)複製到 creative，按一下確認就好。**

[English](README.en.md)

ChunkSync 是一個 Fabric 伺服器端 mod，給「survival 和 creative 兩台伺服器跑在同一台機器上」的玩家群（例如接在 Velocity 後面）。玩家在 survival 選好區塊、按確認，幾秒後這些區塊就會出現在 creative 的同樣位置。喜歡蓋東西的人可以在 creative 拿真正的家當底稿繼續設計，而 creative 的東西永遠不會流回 survival。

- **玩家不用裝任何東西**：只裝在伺服器，原版 client 就能用
- **只動你選的區塊**：creative 其他地方完全不受影響
- **所有維度都能用**：主世界、地獄、終界都可以同步，送到 creative 的同一個維度
- **全部一起帶過去**：方塊、箱子內容、告示牌，還有所有實體（生物、展示框、盔甲座…），**不包含玩家和終界龍**
- **鎖地**：在 creative 用 `/sync lock` 保護自己的建築，別人同步時會自動跳過
- **可以還原**：creative 覆蓋前會先備份，管理員可以用 `/sync undo` 還原
- **不會卡**：工作分散在很多 tick 裡做，每 tick 有時間上限
- **中英文**：依照每個玩家的遊戲語言，顯示繁體中文或英文

## 玩家怎麼用

### 在 survival：把建築送到 creative

1. 站到想複製的區塊裡，輸入 `/sync add`。
   - 綠色的牆＝已選，相鄰的區塊會連成一個框
   - 黃色＝你現在站的區塊
   - 紅色＝在 creative 被別人鎖住，不能選
2. 每個想要的區塊都做一次（最多 **16 個，要在 4×4 個區塊的範圍內**）。
3. 輸入 `/sync send`，按 **[確認]**。
4. 到 creative（`/server creative`），建築就在同樣的座標。

| 指令 | 做什麼 |
|---|---|
| `/sync help` | 一步一步的教學 |
| `/sync add` | 加入你站的區塊 |
| `/sync remove` | 移除你站的區塊 |
| `/sync list` | 列出已選的區塊 |
| `/sync clear` | 清空選取 |
| `/sync send` | 檢查選取，跳出確認按鈕 |

> ⚠️ creative 同樣位置原本的東西會**被蓋掉**，包含生物。

### 在 creative：鎖住自己的地

| 指令 | 做什麼 |
|---|---|
| `/sync lock` | 鎖住你站的區塊，之後只有你能同步到這裡 |
| `/sync unlock` | 解除你在這裡的鎖 |
| `/sync locks` | 列出你鎖的區塊；30 秒內用**藍框**標出你的、**紅框**標出別人的 |

- 每人最多鎖 16 個區塊。
- 別人送來的區塊如果有你鎖的，那幾個會被**跳過**，其他照常同步，雙方都會收到通知。
- 鎖只擋「被同步蓋掉」，**不擋**別人直接在 creative 蓋東西或拆東西。

## 管理員

| 伺服器 | 指令 | 說明 |
|---|---|---|
| survival | `/sync admin send <x1> <z1> <x2> <z2>` | 用**區塊座標**（方塊座標 ÷ 16）複製一個長方形，最多 64 個區塊，會自動載入區塊。console 也能用 |
| creative | `/sync status` | 目前在做什麼、排隊幾個 |
| creative | `/sync undo` | 還原最近一次同步蓋掉的東西（可以連續用） |
| creative | `/sync admin lock <x> <z>` | 用伺服器名義鎖住區塊，**所有人**都不能同步到這裡（例如保護大廳） |
| creative | `/sync admin unlock <x> <z>` | 解除任何人的鎖。OP 站在區塊裡打 `/sync unlock` 也可以 |

### 安裝

1. 兩台都裝 Fabric Loader、Fabric API，和對應 Minecraft 版本的 ChunkSync jar。
2. 各開一次，會產生 `config/chunksync.json`。creative 那台改成 `"role": "creative"`。
3. 兩台的 `queueDir` 要指向**同一個資料夾**，兩台伺服器都要能讀寫。建議用絕對路徑，例如 `/srv/minecraft/sync-queue`。

### 設定 `config/chunksync.json`

| 欄位 | 預設 | 說明 |
|---|---|---|
| `role` | `survival` | `survival` 或 `creative` |
| `queueDir` | `../sync-queue` | 共用資料夾；相對路徑從伺服器資料夾算起 |
| `maxChunks` | `16` | 一次最多幾個區塊 |
| `maxSpan` | `4` | 選取要在 maxSpan × maxSpan 個區塊範圍內 |
| `cooldownSeconds` | `60` | 每個玩家送出後要等多久 |
| `maxLocksPerPlayer` | `16` | 每個玩家在 creative 最多鎖幾個區塊 |
| `dimensions` | `["*"]` | 允許同步和鎖地的維度。`"*"`＝所有維度（主世界、地獄、終界，以及 mod 加的維度）；也可以只列出幾個，例如 `["minecraft:overworld", "minecraft:the_nether"]` |
| `tickBudgetMs` | `15` | 每 tick 最多花多少毫秒做同步 |
| `keepArchived` | `20` | `archive/` 保留幾份 |
| `keepUndo` | `10` | creative 保留幾份 undo |

### 運作方式

```
survival：/sync send → [確認] → 區塊存成 <queueDir>/pending/<job>.nbt
creative：拿到工作 → 跳過被鎖的區塊 → 先備份 → 移除舊實體 → 貼上 → 寫 done/<job>.txt
survival：看到 done/<job>.txt → 通知玩家（包含被跳過的區塊）
```

共用資料夾的內容：

```
pending/     survival 送出的工作（先寫 .tmp 再改名，不會讀到寫一半的檔案）
working/     creative 正在處理的工作（伺服器中途關掉，下次開機會放回 pending）
archive/     處理完的工作
done/        <job>.txt：結果，survival 讀到後通知玩家
failed/      <job>.txt：失敗原因
locks.json   鎖地資料（creative 寫，survival 讀）
```

- 每個區塊存成 16×16×16 的原版**結構方塊格式**（structure template），每份都帶 `DataVersion`。creative 的 Minecraft 比 survival **新**的時候，會用 Minecraft 自己的 DataFixer 升級資料；survival 比 creative 新則會拒絕。
- creative 的 undo 備份放在 `<creative 世界>/chunksync-undo/`。

## 支援的版本

| Minecraft | Fabric API | Jar |
|---|---|---|
| 26.3 | 0.166.2+26.3 以上 | `chunksync-<版本>+mc26.3.jar` |
| 26.4 | 0.169.3+26.4 以上 | `chunksync-<版本>+mc26.4.jar` |

## 編譯

需要 Java 25。如果系統預設不是 Java 25，先把 `JAVA_HOME` 指到 Java 25（例如 Minecraft 啟動器附的 `java-runtime-epsilon`）。

```powershell
$env:JAVA_HOME = '<Java 25 的資料夾>'
.\gradlew.bat build '-Pmc=26.3'
.\gradlew.bat build '-Pmc=26.4'
```

jar 在 `build/libs/chunksync-<版本>+mc<Minecraft 版本>.jar`。`-Pmc=26.4` 要加引號，不然 PowerShell 會把 `.4` 拆開。

### 支援新的 Minecraft 版本

1. 在 `versions/` 新增 `<版本>.properties`（`minecraft_version`、`fabric_api_version`、`mc_range`）
2. 複製一份 `src/compat/mc<舊版>/java` 成 `src/compat/mc<新版>/java`
3. `.\gradlew.bat build '-Pmc=<新版>'`，有錯誤通常只需要改 `compat/` 裡的檔案或 `Slices.java`（所有用到 Minecraft 內部程式碼的地方都在這裡，沒有用 mixin）
4. 用 `scripts/local-test.ps1` 跑一次本機測試（先照腳本開頭的說明設定 Java 和測試伺服器的路徑）：會開兩台測試伺服器、同步一個測試建築、在 creative 檢查結果、測 undo 和鎖地，最後關掉伺服器

## 授權：開放原始碼、非商業使用

原始碼完全公開，採用 **[PolyForm Noncommercial 1.0.0](LICENSE.md)** 授權。

✅ **可以**
- 免費下載、使用，裝在你自己的伺服器
- 閱讀、修改原始碼，做成你自己的版本
- 分享原版或你改過的版本給別人
- 學校、社團、非營利組織使用

❌ **不可以**
- **拿來賺錢**：例如賣這個 mod、把它包進付費的伺服器方案或服務、用它做付費功能

分享時（不管有沒有修改）要附上 [LICENSE.md](LICENSE.md) 或授權網址，以及檔案開頭那行 `Required Notice`。

> 嚴格來說，「禁止商業使用」不符合 OSI 對「open source」的定義，所以比較精確的說法是「原始碼公開（source-available）、非商業使用」。

## 🤖 關於 AI

這個 mod 的程式碼、測試腳本和說明文件，主要是由 AI（Anthropic 的 Claude）在 L31AM 的指示下寫出來的。L31AM 負責決定功能、在遊戲裡測試和驗收。
