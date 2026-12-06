package org.searlelab.context.io;

import java.io.File;
import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;

import org.searlelab.context.datastructures.IsolationWindow;

import edu.washington.gs.maccoss.encyclopedia.datastructures.AminoAcidConstants;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.PeptideUtils;

final class BootstrapLibraryMetadata {
	record Row(String sequence, double mz, byte charge, double start, double stop, double peakStart, double peakStop) {
		boolean validTarget() {
			return Double.isFinite(mz) && mz > 0 && charge > 0 && Double.isFinite(start) && Double.isFinite(stop)
					&& start >= -Float.MAX_VALUE && stop <= Float.MAX_VALUE;
		}

		boolean hasMeasuredPeak() {
			return Double.isFinite(peakStart) && Double.isFinite(peakStop) && peakStart < peakStop;
		}

		IsolationWindow assayRow(boolean entrapment) {
			return new IsolationWindow(sequence, mz, charge, (float) start, (float) stop, entrapment);
		}
	}

	record LibraryRows(List<Row> rows, Double expectedPeakWidth) {
	}

	private BootstrapLibraryMetadata() {
	}

	static LibraryRows load(File source, double halfWidthSeconds) throws IOException, SQLException, DataFormatException {
		AminoAcidConstants constants = new AminoAcidConstants();
		LibraryFile library = new LibraryFile();
		try {
			library.openFile(source);
			ArrayList<LibraryEntry> entries = library.getAllEntries(false, constants);
			// The pinned loader groups by e.rowid, including duplicate peptide/charge rows.
			Double expectedPeakWidth = positiveMetadataNumber(library.getMetadata().get("-expectedPeakWidth"));
			ArrayList<Row> rows = new ArrayList<>(entries.size());
			try (var connection = library.getConnection(); Statement statement = connection.createStatement()) {
				boolean hasPeakStart = false;
				boolean hasPeakStop = false;
				try (ResultSet columns = statement.executeQuery("PRAGMA table_info(entries)")) {
					while (columns.next()) {
						hasPeakStart |= "RTInSecondsStart".equalsIgnoreCase(columns.getString("name"));
						hasPeakStop |= "RTInSecondsStop".equalsIgnoreCase(columns.getString("name"));
					}
				}
				String bounds = hasPeakStart && hasPeakStop ? "RTInSecondsStart, RTInSecondsStop" : "NULL, NULL";
				String query = "SELECT rowid, PeptideModSeq, PrecursorMZ, PrecursorCharge, RTInSeconds, "
						+ bounds + " FROM entries ORDER BY rowid";
				try (ResultSet result = statement.executeQuery(query)) {
					while (result.next()) {
						long rowId = result.getLong(1);
						double mz = nullableDouble(result, 3);
						int charge = result.getInt(4);
						double center = nullableDouble(result, 5);
						double peakStart = nullableDouble(result, 6);
						double peakStop = nullableDouble(result, 7);
						String sequence = PeptideUtils.getCorrectedMasses(result.getString(2), constants);
						if (rows.size() >= entries.size()) {
							throw new IOException("Library metadata has extra row " + rowId);
						}
						LibraryEntry entry = entries.get(rows.size());
						if (!sequence.equals(entry.getPeptideModSeq()) || (byte) charge != entry.getPrecursorCharge()
								|| Double.compare(result.getDouble(3), entry.getPrecursorMZ()) != 0
								|| (Double.isFinite(center) && Float.compare((float) center, entry.getRetentionTimeInSec()) != 0)) {
							throw new IOException("Library metadata order differs from the loaded entry at row " + rowId);
						}
						rows.add(row(entry.getAccuratePeptideModSeq(constants), mz, charge, center, peakStart,
								peakStop, halfWidthSeconds));
					}
				}
			}
			if (rows.size() != entries.size()) {
				throw new IOException("Library metadata row count differs from the loaded entries");
			}
			return new LibraryRows(rows, expectedPeakWidth);
		} finally {
			library.close();
		}
	}

	static Row row(String sequence, double mz, int charge, double center, double peakStart, double peakStop,
			double halfWidthSeconds) {
		byte validCharge = charge > 0 && charge <= Byte.MAX_VALUE ? (byte) charge : 0;
		return new Row(sequence, mz, validCharge, center - halfWidthSeconds, center + halfWidthSeconds, peakStart, peakStop);
	}

	static Double positiveMetadataNumber(String value) {
		if (value == null) {
			return null;
		}
		try {
			double parsed = Double.parseDouble(value);
			return Double.isFinite(parsed) && parsed > 0 ? parsed : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static double nullableDouble(ResultSet result, int column) throws SQLException {
		double value = result.getDouble(column);
		return result.wasNull() ? Double.NaN : value;
	}
}
