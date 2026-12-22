package com.fk2play;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 3.0-test (6e livraison) : compare deux lectures de l'etat du Honda (Java pur, teste hors Android).
 * Un champ qui change plus de NOISY_MAX fois en NOISY_WINDOW_MS est mis en sourdine.
 */
final class HondaDiff {
    static final int NOISY_MAX = 6;
    static final long NOISY_WINDOW_MS = 60000;

    private Map<String, String> last;
    private final Map<String, List<Long>> changes = new HashMap<String, List<Long>>();
    private final Map<String, Boolean> muted = new HashMap<String, Boolean>();

    /** @return null a la premiere lecture, "" sans changement, sinon « champ avant -> apres, ... ». */
    String update(Map<String, String> now, long t) {
        if (last == null) {
            last = now;
            return null;
        }
        StringBuilder diff = new StringBuilder();
        for (Map.Entry<String, String> e : now.entrySet()) {
            String k = e.getKey();
            String before = last.get(k);
            String after = e.getValue();
            if (after.equals(before)) continue;
            if (Boolean.TRUE.equals(muted.get(k))) continue;
            List<Long> l = changes.get(k);
            if (l == null) { l = new ArrayList<Long>(); changes.put(k, l); }
            l.add(t);
            while (!l.isEmpty() && t - l.get(0) > NOISY_WINDOW_MS) l.remove(0);
            if (diff.length() > 0) diff.append(", ");
            diff.append(k).append(' ').append(before).append(" -> ").append(after);
            if (l.size() > NOISY_MAX) {
                muted.put(k, Boolean.TRUE);
                diff.append(Tr.s(" (change sans arret : plus note)", " (keeps changing: no longer logged)"));
            }
        }
        last = now;
        return diff.toString();
    }
}
