package org.searlelab.context.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.searlelab.context.gui.JobQueue.State;

public class JobQueueTest {

	private static RunSettings settings(String acquisition) {
		return new RunSettings(RunSettings.Engine.PERCOLATOR, new File(acquisition), new File("l.elib"), new File("f.fasta"),
				new File("assay.csv"), new File("out"), "run", 0.01f, 1, "q2pep", "", null, false);
	}

	private static void await(JobQueue.Entry entry, State state) throws InterruptedException {
		for (int i = 0; i < 500 && entry.state != state; i++) Thread.sleep(10);
		assertEquals(state, entry.state);
	}

	@Test
	public void runsOneAtATimeInOrderAndSurvivesAFailure() throws Exception {
		List<String> order = new CopyOnWriteArrayList<>();
		CountDownLatch release = new CountDownLatch(1);
		JobQueue queue = new JobQueue((entry, changed) -> {
			order.add(entry.settings.acquisition().getName());
			assertTrue(release.await(5, TimeUnit.SECONDS));
			if (order.size() == 1) throw new IllegalStateException("broke");
		}, entry -> {
		});
		JobQueue.Entry first = queue.add(settings("a.dia"));
		JobQueue.Entry second = queue.add(settings("b.dia"));
		await(first, State.RUNNING);
		assertEquals(State.QUEUED, second.state);
		assertTrue(queue.isPending(settings("b.dia")));
		release.countDown();
		await(second, State.DONE);
		assertEquals(State.FAILED, first.state);
		assertEquals("broke", first.message);
		assertEquals(List.of("a.dia", "b.dia"), order);
	}

	@Test
	public void cancellingStopsTheRunningProcessAndSkipsAQueuedJob() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		List<String> ran = new CopyOnWriteArrayList<>();
		JobQueue queue = new JobQueue((entry, changed) -> {
			ran.add(entry.settings.acquisition().getName());
			// A process that would outlast the test unless it is stopped.
			entry.runner.run(List.of(new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp",
					System.getProperty("java.class.path"), Sleeper.class.getName()), line -> started.countDown());
		}, entry -> {
		});
		JobQueue.Entry running = queue.add(settings("a.dia"));
		JobQueue.Entry waiting = queue.add(settings("b.dia"));
		assertTrue(started.await(20, TimeUnit.SECONDS));
		queue.cancel(waiting);
		queue.cancel(running);
		await(running, State.CANCELLED);
		assertEquals(State.CANCELLED, waiting.state);
		assertEquals(List.of("a.dia"), ran);
	}

	@Test
	public void followsProgressFromTheLog() {
		JobQueue.Entry entry = new JobQueue((e, changed) -> {
		}, e -> {
		}).add(settings("a.dia"));
		assertTrue(FeatureWorker.follow(entry, "[19:00:08] Calculating features..."));
		assertEquals(RunStage.SCORE, entry.stage);
		assertTrue(FeatureWorker.follow(entry, "45%\tWorking on 550.3 to 552.3 m/z"));
		assertEquals(0.45, entry.fraction, 1e-9);
	}

	public static final class Sleeper {
		public static void main(String[] args) throws InterruptedException {
			System.out.println("started");
			Thread.sleep(60_000);
		}
	}
}
