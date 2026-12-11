package dev.lam.chunksync;

import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;

/**
 * Server-side translations. Players whose game language starts with "zh" get
 * Traditional Chinese, everyone else (and the console) gets English.
 */
public final class Lang {
	private static final Map<String, String> EN = new HashMap<>();
	private static final Map<String, String> ZH = new HashMap<>();

	private static void put(String key, String en, String zh) {
		EN.put(key, en);
		ZH.put(key, zh);
	}

	static {
		put("only_players", "Only players can use this command.", "這個指令只能由玩家使用。");
		put("bad_dimension", "Syncing is not allowed in this dimension (allowed: %s).", "這個維度不能同步（目前只開放：%s）。");
		put("already_selected", "Chunk %s is already selected.", "區塊 %s 已經選了。");
		put("too_many", "You can select at most %s chunks.", "最多只能選 %s 個區塊。");
		put("too_wide", "Your selection must fit inside %sx%s chunks.", "選取範圍要在 %sx%s 個區塊之內。");
		put("added", "Added chunk %s (%s/%s).", "已加入區塊 %s（%s/%s）");
		put("not_selected", "The chunk you are standing in is not selected.", "你站的區塊不在選取裡。");
		put("removed", "Removed chunk %s (%s left).", "已移除區塊 %s（剩 %s 個）");
		put("nothing_selected", "You haven't selected any chunks. Stand in a chunk and type /sync add.", "你還沒有選任何區塊。站到想同步的區塊裡打 /sync add。");
		put("list", "Selected %s chunks: %s", "已選 %s 個區塊：%s");
		put("cleared", "Selection cleared.", "已清空選取。");
		put("confirm_question", "Copy these %s chunks to the creative server?", "要把這 %s 個區塊同步到 creative 嗎？");
		put("confirm_warning", "Blocks and mobs in the same place on creative will be replaced.", "creative 同樣位置原本的方塊和生物都會被蓋掉。");
		put("btn_confirm", "[Confirm]", "[確認]");
		put("btn_confirm_hover", "Start syncing", "開始同步");
		put("btn_cancel", "[Cancel]", "[取消]");
		put("btn_cancel_hover", "Don't send; your selection is kept", "不送出，選取會保留");
		put("cancelled", "Cancelled. Your selection is kept.", "已取消，選取還在。");
		put("busy", "Your last sync isn't finished yet, please wait.", "你上一次的同步還沒完成，請稍等。");
		put("cooldown", "Please wait %s more seconds before syncing again.", "請再等 %s 秒才能再同步。");
		put("wrong_dimension", "Go back to the dimension where you made your selection.", "請回到你選取區塊的那個維度再送出。");
		put("too_far", "Chunk %s is too far away (not loaded). Move closer and try again.", "區塊 %s 離你太遠（沒有載入），請站近一點再送出。");
		put("no_confirm", "Nothing is waiting for confirmation (or 60 seconds passed). Use /sync send again.", "沒有等待確認的同步（或已超過 60 秒），請重新 /sync send。");
		put("copying", "Copying %s chunks…", "正在複製 %s 個區塊…");
		put("admin_too_many", "Admins can copy at most %s chunks at once.", "管理員一次最多 %s 個區塊。");
		put("admin_busy", "The previous admin sync is still running.", "上一個管理員同步還在進行。");
		put("admin_copying", "Copying %s chunks (admin)…", "正在複製 %s 個區塊（管理員）…");
		put("capture_failed", "Copying failed: %s", "複製區塊時出錯了：%s");
		put("write_failed", "Saving failed: %s", "存檔失敗：%s");
		put("sent", "Sent %s chunks. You'll be told when creative is done.", "已送出 %s 個區塊，creative 處理好會通知你。");
		put("creative_done", "Done! %s chunks are now on the creative server.", "creative 已完成同步：%s 個區塊已經在 creative 了。");
		put("creative_failed", "The creative server could not apply your sync: %s", "creative 同步失敗：%s");
		put("load_timeout", "chunks took too long to load", "區塊載入逾時");
		put("raw", "%s", "%s");
		put("chunk_fmt", "[%s, %s] (blocks %s, %s)", "[%s, %s]（方塊 %s, %s）");

		// locks
		put("locked_by", "Chunk %s is locked on creative by %s, so it can't be synced.", "區塊 %s 在 creative 被 %s 鎖住了，不能同步。");
		put("confirm_locked", "%s of them were locked on creative since you picked them and will be skipped.", "其中 %s 個在 creative 已經被別人鎖住，會被跳過。");
		put("skipped_locked", "%s locked chunk(s) were skipped: %s", "有 %s 個區塊被鎖住，已跳過：%s");
		put("skipped_item", "[%s, %s] (locked by %s)", "[%s, %s]（%s 鎖的）");
		put("lock_ok", "Locked chunk %s — only you can sync into it now (%s/%s).", "已鎖住區塊 %s，現在只有你能同步到這裡（%s/%s）。");
		put("lock_already_mine", "You already locked chunk %s.", "區塊 %s 你已經鎖了。");
		put("lock_taken", "Chunk %s is already locked by %s.", "區塊 %s 已經被 %s 鎖住了。");
		put("lock_limit", "You can lock at most %s chunks. Use /sync unlock somewhere first.", "最多只能鎖 %s 個區塊，請先到其他地方 /sync unlock。");
		put("unlock_ok", "Unlocked chunk %s.", "已解鎖區塊 %s。");
		put("unlock_not_locked", "The chunk you are standing in isn't locked.", "你站的區塊沒有被鎖。");
		put("unlock_not_yours", "This chunk was locked by %s. Only they (or an admin) can unlock it.", "這個區塊是 %s 鎖的，只有他本人或管理員能解鎖。");
		put("locks_none", "You haven't locked any chunks. Showing other players' locks (red) for 30 seconds.", "你沒有鎖任何區塊。接下來 30 秒會用紅框顯示別人鎖的區塊。");
		put("locks_list", "Your locks (%s/%s): %s — blue = yours, red = others', shown for 30 seconds.", "你鎖的區塊（%s/%s）：%s。藍框＝你的，紅框＝別人的，顯示 30 秒。");
		put("admin_lock_ok", "Chunk %s is now locked by the server — nobody can sync into it.", "區塊 %s 已由伺服器鎖住，所有人都不能同步到這裡。");

		// creative
		put("status", "ChunkSync (creative): %s; %s waiting; %s undo(s) available.\nShared folder: %s", "ChunkSync（creative）：%s；排隊中 %s 個；可以 undo %s 次。\n共用資料夾：%s");
		put("status_idle", "idle", "閒置");
		put("status_busy", "working on %s (%s steps left)", "正在處理 %s（剩 %s 步）");
		put("undo_busy", "A sync is running. Wait for it to finish before undoing.", "正在處理同步，請等它完成再 undo。");
		put("undo_none", "Nothing to undo.", "沒有可以還原的紀錄。");
		put("undo_read_failed", "Could not read the undo file: %s", "讀取還原檔失敗：%s");
		put("undo_start", "Undoing %s…", "開始還原 %s…");
		put("undo_running", "Restoring %s (%s chunks)…", "正在還原 %s（%s 個區塊）…");
		put("undo_done", "Restored %s.", "已還原 %s。");
		put("incoming", "%s is syncing %s chunks here…", "%s 正在同步 %s 個區塊過來…");
		put("applied", "%s synced %s chunks.", "%s 同步了 %s 個區塊。");
		put("job_failed", "Sync %s failed: %s", "同步 %s 失敗：%s");
		put("err_read", "could not read the file: %s", "讀檔失敗：%s");
		put("err_newer", "the survival server runs a newer Minecraft than creative; update creative first", "survival 的 Minecraft 版本比 creative 新，請先更新 creative");
		put("err_dimension", "creative has no dimension %s", "creative 沒有這個維度：%s");

		// help
		put("help_survival", """
				§6=== ChunkSync — copy your build to the creative server ===
				§71. Stand in a chunk you want to copy and type §e/sync add§7.
				§7   Green walls = selected (touching chunks merge into one shape),
				§7   yellow = the chunk you are standing in, red = locked on creative by someone else.
				§72. Repeat for every chunk (max §f%s§7, inside §f%sx%s§7 chunks).
				§73. Type §e/sync send§7 and click §a[Confirm]§7.
				§74. Join creative with §e/server creative§7 — your build is there.
				§6Commands
				§e/sync add§7 / §e/sync remove§7  add / remove the chunk you stand in
				§e/sync list§7  show your selection   §e/sync clear§7  start over
				§e/sync send§7  check and send (asks to confirm)
				§cWhatever is in the same place on creative gets replaced, mobs included.
				§7You can sync again after §f%s§7 seconds.""",
				"""
				§6=== ChunkSync：把 survival 的建築複製到 creative ===
				§71. 站到想複製的區塊裡，輸入 §e/sync add§7。
				§7   綠色牆＝已選（相鄰的區塊會連成一個框），
				§7   黃色＝你現在站的區塊，紅色＝在 creative 被別人鎖住。
				§72. 每個區塊都重複一次（最多 §f%s§7 個，要在 §f%sx%s§7 個區塊之內）。
				§73. 輸入 §e/sync send§7，按 §a[確認]§7。
				§74. 用 §e/server creative§7 到 creative，建築就在那裡。
				§6指令
				§e/sync add§7／§e/sync remove§7  加入／移除你站的區塊
				§e/sync list§7  看已選的區塊   §e/sync clear§7  全部重選
				§e/sync send§7  檢查並送出（會要你確認）
				§ccreative 同樣位置原本的東西會被蓋掉，包含生物。
				§7送出後要等 §f%s§7 秒才能再同步。""");
		put("help_admin", "§6Admin: §e/sync admin send <x1> <z1> <x2> <z2>§7 — copy a rectangle of chunks (chunk coordinates = block / 16).",
				"§6管理員：§e/sync admin send <x1> <z1> <x2> <z2>§7 — 複製一個長方形的區塊（區塊座標＝方塊座標 ÷ 16）。");
		put("help_creative", """
				§6=== ChunkSync (creative) ===
				§7Builds are sent from the survival server with §e/sync§7 there.
				§6Protect your creative build
				§e/sync lock§7    lock the chunk you stand in — other players' syncs skip it
				§e/sync unlock§7  remove your lock here
				§e/sync locks§7   list your locks; blue walls = yours, red = others'
				§7You can lock up to %s chunks. Locks only stop syncs, not building.
				§6Admins: §e/sync status§7, §e/sync undo§7, §e/sync admin lock|unlock <x> <z>§7 (chunk coords)""",
				"""
				§6=== ChunkSync（creative）===
				§7建築是在 survival 用 §e/sync§7 送過來的。
				§6保護你在 creative 的建築
				§e/sync lock§7    鎖住你站的區塊，別人同步時會跳過它
				§e/sync unlock§7  解除你在這裡的鎖
				§e/sync locks§7   列出你鎖的區塊；藍框＝你的，紅框＝別人的
				§7最多可以鎖 %s 個區塊。鎖只擋同步，不擋別人蓋東西或拆東西。
				§6管理員：§e/sync status§7、§e/sync undo§7、§e/sync admin lock|unlock <x> <z>§7（區塊座標）""");
	}

	private Lang() {
	}

	public static boolean isChinese(ServerPlayer p) {
		if (p == null) return false;
		String lang = p.clientInformation().language();
		return lang != null && lang.toLowerCase().startsWith("zh");
	}

	/** Translate for a player (null = console, English). */
	public static String t(ServerPlayer p, String key, Object... args) {
		Map<String, String> m = isChinese(p) ? ZH : EN;
		String s = m.getOrDefault(key, EN.getOrDefault(key, key));
		return args.length == 0 ? s : String.format(s, args);
	}

	/** English text, for logs and files. */
	public static String en(String key, Object... args) {
		return t(null, key, args);
	}
}
