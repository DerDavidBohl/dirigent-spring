package org.davidbohl.dirigent.utility.process;

public record ProcessResult(int exitCode, String stdout, String stderr, boolean timedOut) {
	public ProcessResult(int exitCode, String stdout, String stderr) {
		this(exitCode, stdout, stderr, false);
	}
}