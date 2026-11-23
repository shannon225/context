package org.searlelab.context.io;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;

import org.searlelab.context.io.BootstrapLibraryMetadata.Exclusion;
import org.searlelab.context.io.BootstrapLibraryMetadata.Row;

final class FixedWindowGrid {
	private static final double ISOTOPE_MASS_DELTA = 1.00335;
	private static final double MASS_EPSILON = 1e-9;
	static final Comparator<MassWindow> WINDOW_ORDER = Comparator.comparingDouble(MassWindow::lower)
			.thenComparingDouble(MassWindow::upper);

	record MassWindow(double lower, double upper) {
		double edgeDistance(double mz) {
			return Math.min(mz - lower, upper - mz);
		}
	}

	record Scan(int index, int fraction, double time) {
	}

	record Placement(MassWindow window, Exclusion exclusion) {
	}

	private final Map<MassWindow, ArrayList<Scan>> scansByWindow;
	private final List<MassWindow> windows;

	static FixedWindowGrid read(EncyclopeDIAFile dia) throws IOException, SQLException {
		// The pinned summary reader converts the edges through a float Range and sets the fraction to zero.
		// Read the exact metadata directly, without reading legacy TIC or spectrum blobs.
		Map<MassWindow, ArrayList<Scan>> scans = new HashMap<>();
		try (var connection = dia.getConnection(); var statement = connection.createStatement()) {
			boolean hasFraction = false;
			try (ResultSet columns = statement.executeQuery("PRAGMA table_info(spectra)")) {
				while (columns.next()) {
					hasFraction |= "Fraction".equalsIgnoreCase(columns.getString("name"));
				}
			}
			String fractionColumn = hasFraction ? "Fraction" : "0";
			try (ResultSet rows = statement.executeQuery("""
					SELECT IsolationWindowLower, IsolationWindowUpper, ScanStartTime, SpectrumIndex,
					""" + fractionColumn + " FROM spectra ORDER BY ScanStartTime, SpectrumIndex")) {
				while (rows.next()) {
					MassWindow window = new MassWindow(rows.getDouble(1), rows.getDouble(2));
					double time = rows.getDouble(3);
					if (!(Double.isFinite(window.lower) && Double.isFinite(window.upper)
							&& window.lower < window.upper && Double.isFinite(time))) {
						throw new IOException("Invalid MS2 window or timestamp at spectrum " + rows.getInt(4));
					}
					scans.computeIfAbsent(window, key -> new ArrayList<>())
							.add(new Scan(rows.getInt(4), rows.getInt(5), time));
				}
			}
		}
		return new FixedWindowGrid(scans);
	}

	FixedWindowGrid(Map<MassWindow, ArrayList<Scan>> scans) {
		scansByWindow = scans;
		windows = scans.keySet().stream().sorted(WINDOW_ORDER).toList();
	}

	int windowCount() {
		return windows.size();
	}

	Placement place(Row row, BootstrapOptions.WindowMode mode) {
		if (row.exclusion() != null) {
			return new Placement(null, row.exclusion());
		}
		if (row.peakStart() < row.start() || row.peakStop() > row.stop()) {
			return new Placement(null, Exclusion.PEAK_OUTSIDE_SCHEDULE);
		}
		boolean massEligible = false;
		MassWindow best = null;
		double bestDistance = Double.NEGATIVE_INFINITY;
		double m1 = row.mz() + ISOTOPE_MASS_DELTA / row.charge();
		for (MassWindow window : windows) {
			if (window.lower > row.mz() + MASS_EPSILON) {
				break;
			}
			double distance = window.edgeDistance(row.mz());
			if (m1 > window.upper + MASS_EPSILON || distance + MASS_EPSILON < mode.minEdgeMz) {
				continue;
			}
			massEligible = true;
			ArrayList<Scan> scans = scansByWindow.get(window);
			int first = boundary(scans, row.start(), false);
			if (first < scans.size() && scans.get(first).time <= row.stop() && distance > bestDistance + MASS_EPSILON) {
				best = window;
				bestDistance = distance;
			}
		}
		if (best != null) {
			return new Placement(best, null);
		}
		return new Placement(null, massEligible ? Exclusion.NO_MS2_IN_SCHEDULE : Exclusion.NO_ELIGIBLE_MASS_WINDOW);
	}

	List<Scan> scans(MassWindow window, double start, double stop) {
		ArrayList<Scan> scans = scansByWindow.get(window);
		return scans.subList(boundary(scans, start, false), boundary(scans, stop, true));
	}

	private static int boundary(List<Scan> scans, double time, boolean afterEquals) {
		int low = 0;
		int high = scans.size();
		while (low < high) {
			int mid = (low + high) >>> 1;
			double current = scans.get(mid).time;
			if (current < time || (afterEquals && current == time)) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return low;
	}
}
