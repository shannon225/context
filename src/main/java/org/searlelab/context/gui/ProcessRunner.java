package org.searlelab.context.gui;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.List;
import java.util.function.Consumer;

/** Runs one child process at a time and can stop it, with anything it started, from another thread. */
final class ProcessRunner {
	private Process process;
	private boolean cancelled;

	/** Runs the command, passing each line of its output on, and returns its exit code. */
	int run(List<String> command, Consumer<String> lines) throws IOException, InterruptedException {
		Process started;
		synchronized (this) {
			if (cancelled) throw new InterruptedException("Cancelled");
			started = process = new ProcessBuilder(command).redirectErrorStream(true).start();
		}
		try (BufferedReader out = new BufferedReader(new InputStreamReader(started.getInputStream(), Charset.defaultCharset()))) {
			for (String line = out.readLine(); line != null; line = out.readLine()) lines.accept(line);
		} catch (IOException e) {
			// Stopping the process can close its output while it is being read.
			if (!isCancelled()) throw e;
		}
		int exit = started.waitFor();
		if (isCancelled()) throw new InterruptedException("Cancelled");
		return exit;
	}

	synchronized void cancel() {
		cancelled = true;
		if (process == null) return;
		process.descendants().forEach(ProcessHandle::destroy);
		process.destroy();
	}

	synchronized boolean isCancelled() {
		return cancelled;
	}
}
