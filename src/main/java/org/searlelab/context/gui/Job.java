package org.searlelab.context.gui;

/** One row of the Jobs table. {@code fraction} fills the progress bar; {@code status} is written on it. */
public record Job(String file, String type, double fraction, String status) {
}
