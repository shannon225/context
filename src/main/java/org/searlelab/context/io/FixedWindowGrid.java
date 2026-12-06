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

import org.searlelab.context.io.BootstrapLibraryMetadata.Row;

final class FixedWindowGrid {
	static final Comparator<MassWindow> WINDOW_ORDER = Comparator.comparingDouble(MassWindow::lower)
			.thenComparingDouble(MassWindow::upper);

	record MassWindow(double lower, double upper) {
		double edgeDistance(double mz) {
			return Math.min(mz - lower, upper - mz);
		}
	}

	record Scan(int index, int fraction, double time) {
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
					if (rows.getObject(1) == null || rows.getObject(2) == null || rows.getObject(3) == null
							|| !(Double.isFinite(window.lower) && Double.isFinite(window.upper)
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

	MassWindow place(Row row) {
		if (!row.validTarget()) {
			return null;
		}
		MassWindow best = null;
		double bestDistance = Double.NEGATIVE_INFINITY;
		// Windows are sorted by lower then upper bound, so equal clearances keep the first window.
		for (MassWindow window : windows) {
			if (window.lower() > row.mz()) {
				break;
			}
			double distance = window.edgeDistance(row.mz());
			if (distance >= 0 && distance > bestDistance && !scans(window, row.start(), row.stop()).isEmpty()) {
				best = window;
				bestDistance = distance;
			}
		}
		return best;
	}

	double recordedMs2Span() {
		double first = Double.POSITIVE_INFINITY;
		double last = Double.NEGATIVE_INFINITY;
		for (List<Scan> scans : scansByWindow.values()) {
			first = Math.min(first, scans.get(0).time());
			last = Math.max(last, scans.get(scans.size() - 1).time());
		}
		return last - first;
	}

	Map<MassWindow, ArrayList<Scan>> scansByWindow() {
		return scansByWindow;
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
