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
	enum Exclusion {
		MISSING_OR_NONFINITE_BOUNDS, NONPOSITIVE_WIDTH_PEAK, RT_OUTSIDE_OBSERVED_PEAK, INVALID_PRECURSOR,
		PEAK_OUTSIDE_SCHEDULE, NO_ELIGIBLE_MASS_WINDOW, NO_MS2_IN_SCHEDULE
	}

	record Row(String sequence, double mz, byte charge, double start, double stop, double peakStart,
			double peakStop, Exclusion exclusion) {
		IsolationWindow assayRow(boolean entrapment) {
			return new IsolationWindow(sequence, mz, charge, (float) start, (float) stop, entrapment);
		}
	}

	private BootstrapLibraryMetadata() {
	}

	static List<Row> load(File source, double halfWidthSeconds) throws IOException, SQLException, DataFormatException {
		AminoAcidConstants constants = new AminoAcidConstants();
		LibraryFile library = new LibraryFile();
		try {
			library.openFile(source);
			ArrayList<LibraryEntry> entries = library.getAllEntries(false, constants);
			// The pinned loader groups by e.rowid, including duplicate peptide/charge rows.
			String query = """
					SELECT rowid, PeptideModSeq, PrecursorMZ, PrecursorCharge, RTInSeconds, RTInSecondsStart, RTInSecondsStop
					FROM entries ORDER BY rowid
					""";
			ArrayList<Row> rows = new ArrayList<>(entries.size());
			try (var connection = library.getConnection();
					Statement statement = connection.createStatement();
					ResultSet result = statement.executeQuery(query)) {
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
							|| Float.compare(result.getFloat(5), entry.getRetentionTimeInSec()) != 0) {
						throw new IOException("Library metadata order differs from the loaded entry at row " + rowId);
					}
					rows.add(row(entry.getAccuratePeptideModSeq(constants), mz, charge, center, peakStart,
							peakStop, halfWidthSeconds));
				}
			}
			if (rows.size() != entries.size()) {
				throw new IOException("Library metadata row count differs from the loaded entries");
			}
			return rows;
		} finally {
			library.close();
		}
	}

	static Row row(String sequence, double mz, int charge, double center, double peakStart, double peakStop,
			double halfWidthSeconds) {
		Exclusion exclusion = null;
		if (!Double.isFinite(peakStart) || !Double.isFinite(peakStop)) {
			exclusion = Exclusion.MISSING_OR_NONFINITE_BOUNDS;
		} else if (peakStop <= peakStart) {
			exclusion = Exclusion.NONPOSITIVE_WIDTH_PEAK;
		} else if (!Double.isFinite(center) || center < peakStart || center > peakStop) {
			exclusion = Exclusion.RT_OUTSIDE_OBSERVED_PEAK;
		} else if (!(Double.isFinite(mz) && mz > 0 && charge > 0 && charge <= Byte.MAX_VALUE)) {
			exclusion = Exclusion.INVALID_PRECURSOR;
		}
		return new Row(sequence, mz, (byte) charge, center - halfWidthSeconds, center + halfWidthSeconds,
				peakStart, peakStop, exclusion);
	}

	private static double nullableDouble(ResultSet result, int column) throws SQLException {
		double value = result.getDouble(column);
		return result.wasNull() ? Double.NaN : value;
	}
}
