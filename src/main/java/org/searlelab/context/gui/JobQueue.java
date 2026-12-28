package org.searlelab.context.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Runs added acquisitions one at a time, in the order they were added. Jobs can be added while one runs. */
final class JobQueue {

	enum State {
		QUEUED, RUNNING, DONE, FAILED, CANCELLED
	}

	/** One job. Written by the queue's thread and read by the window. */
	static final class Entry {
		final RunSettings settings;
		final ProcessRunner runner = new ProcessRunner();
		volatile State state = State.QUEUED;
		volatile RunStage stage = RunStage.LIBRARY;
		volatile double fraction;
		volatile String message = "Queued";

		private Entry(RunSettings settings) {
			this.settings = settings;
		}
	}

	/** Does the work of one job, and throws if it could not. */
	interface Worker {
		void run(Entry entry, Runnable changed) throws Exception;
	}

	private final ExecutorService thread = Executors.newSingleThreadExecutor(task -> {
		Thread t = new Thread(task, "context-job");
		t.setDaemon(true);
		return t;
	});
	private final List<Entry> entries = new ArrayList<>();
	private final Worker worker;
	private final Consumer<Entry> changed;

	JobQueue(Worker worker, Consumer<Entry> changed) {
		this.worker = worker;
		this.changed = changed;
	}

	synchronized Entry add(RunSettings settings) {
		Entry entry = new Entry(settings);
		entries.add(entry);
		thread.execute(() -> run(entry));
		return entry;
	}

	synchronized List<Entry> entries() {
		return List.copyOf(entries);
	}

	/** True if this acquisition is already waiting or running: two runs of it would write the same files. */
	synchronized boolean isPending(RunSettings settings) {
		return entries.stream().anyMatch(e -> (e.state == State.QUEUED || e.state == State.RUNNING)
				&& e.settings.acquisition().getAbsoluteFile().equals(settings.acquisition().getAbsoluteFile()));
	}

	void cancel(Entry entry) {
		synchronized (this) {
			if (entry.state != State.QUEUED && entry.state != State.RUNNING) return;
			entry.runner.cancel();
			if (entry.state == State.QUEUED) {
				entry.state = State.CANCELLED;
				entry.message = "Cancelled";
			}
		}
		changed.accept(entry);
	}

	void cancelAll() {
		entries().forEach(this::cancel);
	}

	private void run(Entry entry) {
		synchronized (this) {
			if (entry.state != State.QUEUED) return;
			entry.state = State.RUNNING;
			entry.message = "Starting";
		}
		changed.accept(entry);
		try {
			worker.run(entry, () -> changed.accept(entry));
			entry.state = State.DONE;
			entry.fraction = 1;
		} catch (Exception e) {
			// The queue is where a job's failure is reported; the jobs after it still run.
			boolean cancelled = entry.runner.isCancelled();
			entry.state = cancelled ? State.CANCELLED : State.FAILED;
			entry.message = cancelled ? "Cancelled" : String.valueOf(e.getMessage());
		}
		changed.accept(entry);
	}
}
