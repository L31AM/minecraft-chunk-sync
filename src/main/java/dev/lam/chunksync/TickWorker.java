package dev.lam.chunksync;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Runs a list of small steps on the server thread, a few per tick, within a time budget.
 * A step returns true when it is finished, false to be tried again next tick.
 */
public class TickWorker {
	public interface Step {
		boolean run() throws Exception;
	}

	private final Deque<Step> steps = new ArrayDeque<>();
	private final Runnable onDone;
	private final java.util.function.Consumer<Exception> onError;
	private boolean finished;

	public TickWorker(Runnable onDone, java.util.function.Consumer<Exception> onError) {
		this.onDone = onDone;
		this.onError = onError;
	}

	public void add(Step step) {
		steps.addLast(step);
	}

	public boolean isFinished() {
		return finished;
	}

	public int remaining() {
		return steps.size();
	}

	/** Call once per tick. */
	public void tick(long budgetNanos) {
		if (finished) return;
		long end = System.nanoTime() + budgetNanos;
		try {
			while (!steps.isEmpty() && System.nanoTime() < end) {
				if (steps.peekFirst().run()) {
					steps.pollFirst();
				} else {
					return; // waiting for something, try next tick
				}
			}
		} catch (Exception e) {
			finished = true;
			onError.accept(e);
			return;
		}
		if (steps.isEmpty()) {
			finished = true;
			onDone.run();
		}
	}
}
