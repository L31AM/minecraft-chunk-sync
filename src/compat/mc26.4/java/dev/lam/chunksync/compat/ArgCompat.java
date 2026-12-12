package dev.lam.chunksync.compat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.arguments.IntegerArgument;

/** Minecraft 26.4 version: command arguments must be Minecraft's own serializable types; raw Brigadier ones are rejected. */
public final class ArgCompat {
	private ArgCompat() {
	}

	public static ArgumentType<Integer> integer() {
		return IntegerArgument.integer();
	}

	public static int getInteger(CommandContext<?> ctx, String name) {
		return IntegerArgument.getInteger(ctx, name);
	}
}
