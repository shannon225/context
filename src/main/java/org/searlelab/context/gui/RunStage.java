package org.searlelab.context.gui;

/** The stages of a raw Context run, each recognised by a line the pipeline already logs. */
public enum RunStage {
	LIBRARY("Prepare the spectral library", "Predict decoy spectra, or reuse stored ones", ""),
	SCORE("Score the acquisition", "Search every library peptide in every isolation window", "Calculating features"),
	SPLIT("Separate scheduled and background peptides", "The mass list decides which peptides are scheduled",
			"Selecting the best feature per precursor"),
	TRAIN("Train on the background", "Learn the model without using the scheduled peptides",
			"Training Percolator on the background", "Iteration 1:"),
	APPLY("Score the scheduled peptides", "Apply the model, then estimate q-values and PEPs", "Rescored ",
			"Final supplied model");

	final String title;
	final String description;
	private final String[] logMarkers;

	RunStage(String title, String description, String... logMarkers) {
		this.title = title;
		this.description = description;
		this.logMarkers = logMarkers;
	}

	/** The stage a log line starts, or {@code current} if it starts none. A run never moves backwards. */
	public static RunStage after(RunStage current, String logLine) {
		for (RunStage stage : values()) {
			for (String marker : stage.logMarkers) {
				if (!marker.isEmpty() && stage.compareTo(current) > 0 && logLine.contains(marker)) return stage;
			}
		}
		return current;
	}
}
