package dev.lam.chunksync;

/** An error with a translation key, so each player sees it in their own language. */
public class SyncError extends RuntimeException {
	public final String key;
	public final Object[] args;

	public SyncError(String key, Object... args) {
		super(Lang.en(key, args));
		this.key = key;
		this.args = args;
	}

	/** Encode for the failed/<job>.txt file: key on the first line, one argument per line. */
	public String encode() {
		StringBuilder b = new StringBuilder(key);
		for (Object a : args) b.append('\n').append(String.valueOf(a).replace('\n', ' '));
		return b.toString();
	}

	/** Any exception -> SyncError (unknown ones keep their message). */
	public static SyncError of(Throwable e) {
		Throwable t = e;
		while (t.getCause() != null && !(t instanceof SyncError)) t = t.getCause();
		if (t instanceof SyncError s) return s;
		return new SyncError("raw", t.getClass().getSimpleName() + ": " + t.getMessage());
	}

	public static SyncError decode(String text) {
		String[] lines = text.strip().split("\n");
		Object[] args = new Object[lines.length - 1];
		System.arraycopy(lines, 1, args, 0, args.length);
		return new SyncError(lines[0].strip(), args);
	}
}
