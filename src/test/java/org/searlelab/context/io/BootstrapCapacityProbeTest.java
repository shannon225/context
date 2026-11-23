package org.searlelab.context.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.BootstrapOptions.WindowMode;
import org.searlelab.context.io.FixedWindowGrid.MassWindow;
import org.searlelab.context.io.FixedWindowGrid.Scan;

public class BootstrapCapacityProbeTest {
	private final List<Row> rows = List.of(row("AK", 100), row("CK", 103), row("DK", 170),
			row("DK", 240), row("EK", 900));
	private final FixedWindowGrid grid = new FixedWindowGrid(Map.of(new MassWindow(499, 501),
			new ArrayList<>(List.of(new Scan(1, 0, 100), new Scan(2, 1, 170), new Scan(3, 0, 240)))));

	@Test
	public void admissionMatchesTargetOnlyBootstrapAndCoverageCountsDistinctRows() {
		int[] checkpoints = {1, 20, 1000};
		var probe = new BootstrapCapacityProbe.Probe(rows, grid, WindowMode.M1);
		for (int seed = 1; seed <= 3; seed++) {
			var trace = probe.trace(seed, 3, 1, checkpoints);
			for (int i = 0; i < checkpoints.length; i++) {
				int budget = checkpoints[i];
				var settings = new BootstrapOptions(WindowMode.M1, 1, 1, 3, 0.5, 0,
						Path.of("unused"), budget, 100, 100);
				var outcome = new WindowAwareBootstrapSelection(settings, rows, grid).select(seed);
				assertEquals(outcome.targets().size(), trace.get(i).acceptedTargets());
				assertEquals(outcome.diagnostics().get("concurrencyRejections"), (int) trace.get(i).capacityRejectedDraws());
			}
			var end = trace.get(2);
			assertEquals(5, end.uniqueRowsVisited());
			assertEquals(4, end.eligibleRowsVisited());
			assertEquals(3, end.eligibleSequencesVisited());
			assertEquals(2, end.acceptedTargets());
			assertEquals(1, end.peakConcurrent());
			assertTrue(end.firstDrawAtCapacity() > 0 && end.firstDrawAtCapacity() <= end.lastAcceptanceDraw());
			assertTrue(end.lastAcceptanceDraw() < 1000);
			assertTrue(end.firstDrawAllEligibleSequences() > 0);
			assertTrue(end.firstDrawAllEligibleRows() >= end.firstDrawAllEligibleSequences());
			assertEquals(0, end.firstDrawRequestedTargets());
		}
	}

	@Test
	public void keepsTrackingCoverageAfterAdmissionGoal() {
		var probe = new BootstrapCapacityProbe.Probe(rows, grid, WindowMode.M1_EDGE03);
		var first = probe.trace(1, 1, 1, new int[] {1000}).get(0);
		assertEquals(1, first.acceptedTargets());
		assertEquals(first.lastAcceptanceDraw(), first.firstDrawRequestedTargets());
		assertTrue(first.firstDrawAllEligibleRows() > first.firstDrawRequestedTargets());
		assertThrows(IllegalArgumentException.class, () -> BootstrapCapacityProbe.parseCheckpoints("20,10"));
		assertThrows(IllegalArgumentException.class, () -> BootstrapCapacityProbe.parseCheckpoints("20,20"));
		assertThrows(IllegalArgumentException.class, () -> BootstrapCapacityProbe.parseCheckpoints("20,"));
	}

	private static Row row(String sequence, double center) {
		return BootstrapLibraryMetadata.row(sequence, 500, 2, center, center - 4, center + 4, 30);
	}
}
