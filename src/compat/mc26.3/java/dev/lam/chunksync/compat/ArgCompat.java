package dev.lam.chunksync.compat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;

/** Minecraft 26.3 version: plain Brigadier integer arguments. */
public final class ArgCompat {
	private ArgCompat() {
	}

	public static ArgumentType<Integer> integer() {
		return IntegerArgumentType.integer();
	}

	public static int getInteger(CommandContext<?> ctx, String name) {
		return IntegerArgumentType.getInteger(ctx, name);
	}
}
