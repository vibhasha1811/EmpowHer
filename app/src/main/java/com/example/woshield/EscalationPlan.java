package com.example.woshield;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java tiered contact escalation plan:
 * Level 1 (first contact immediately) -> after 60s Level 2 (remaining contacts) -> after 60s national helpline 112.
 */
public final class EscalationPlan {

    public static final long ESCALATION_INTERVAL_MS = 60_000L;
    public static final String EMERGENCY_HELPLINE_NUMBER = "112";

    public static final int LEVEL_PRIMARY = 1;
    public static final int LEVEL_SECONDARY = 2;
    public static final int LEVEL_EMERGENCY_112 = 3;

    private EscalationPlan() {
    }

    /**
     * Returns the contact numbers that should be alerted at the requested escalation level.
     */
    public static List<String> getRecipientsForLevel(List<String> allContacts, int level) {
        if (allContacts == null || allContacts.isEmpty()) {
            return Collections.emptyList();
        }
        if (level == LEVEL_PRIMARY) {
            return Collections.singletonList(allContacts.get(0));
        }
        if (level == LEVEL_SECONDARY) {
            if (allContacts.size() > 1) {
                return new ArrayList<>(allContacts.subList(1, allContacts.size()));
            }
            // If only one contact exists, re-alert that contact at Level 2 before escalating to 112.
            return Collections.singletonList(allContacts.get(0));
        }
        if (level >= LEVEL_EMERGENCY_112) {
            return Collections.singletonList(EMERGENCY_HELPLINE_NUMBER);
        }
        return Collections.emptyList();
    }

    /**
     * Advances to the next escalation level, or returns {@link #LEVEL_EMERGENCY_112} as terminal level.
     */
    public static int nextLevel(int currentLevel, boolean hasMoreSecondaryContacts) {
        if (currentLevel < LEVEL_PRIMARY) {
            return LEVEL_PRIMARY;
        }
        if (currentLevel == LEVEL_PRIMARY) {
            return hasMoreSecondaryContacts ? LEVEL_SECONDARY : LEVEL_SECONDARY;
        }
        return LEVEL_EMERGENCY_112;
    }
}
