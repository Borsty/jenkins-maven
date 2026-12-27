package io.jenkins.plugins.mavenstep;

import java.io.Serializable;

/**
 * One execution of Surefire or Failsafe.
 *
 * @param startMillis by the clock of the agent; older reports are from an earlier build
 */
record TestRun(String module, String directory, long startMillis) implements Serializable {}
