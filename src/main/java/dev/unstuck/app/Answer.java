package dev.unstuck.app;

import java.util.List;

/**
 * Why something is stuck and what to do. fix is null when a person must act.
 * by: rule, ai, or nobody (the AI could not find out).
 */
public record Answer(String by, String cause, String where, String fix, String service, Integer pid, String person, String sure, List<Integer> proof, List<Step> steps, double seconds) {
    /** One thing the AI looked at, and what it saw. */
    public record Step(int n, String tool, String asked, String saw) {}
}
