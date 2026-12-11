package dev.lam.chunksync;

import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * Contents of done/&lt;job&gt;.txt.
 * Line 1: number of chunks applied. Following lines: "skip &lt;x&gt; &lt;z&gt; &lt;lock owner name&gt;".
 */
public record DoneFile(int applied, List<Skipped> skipped) {
	public record Skipped(int x, int z, String owner) {
	}

	public String encode() {
		StringBuilder b = new StringBuilder().append(applied);
		for (Skipped s : skipped) b.append("\nskip ").append(s.x).append(' ').append(s.z).append(' ').append(s.owner);
		return b.toString();
	}

	public static DoneFile parse(String text) {
		String[] lines = text.strip().split("\n");
		int applied = 0;
		try {
			applied = Integer.parseInt(lines[0].strip());
		} catch (NumberFormatException ignored) {
		}
		List<Skipped> skipped = new ArrayList<>();
		for (int i = 1; i < lines.length; i++) {
			String[] p = lines[i].strip().split(" ", 4);
			if (p.length >= 4 && p[0].equals("skip")) {
				try {
					skipped.add(new Skipped(Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3]));
				} catch (NumberFormatException ignored) {
				}
			}
		}
		return new DoneFile(applied, skipped);
	}

	public String describeSkipped(ServerPlayer p) {
		StringJoiner j = new StringJoiner(Lang.isChinese(p) ? "、" : ", ");
		for (Skipped s : skipped) j.add(Lang.t(p, "skipped_item", s.x, s.z, s.owner));
		return j.toString();
	}
}
