package com.arrowdatatech.adt_production_report.job.service;

import java.time.OffsetDateTime;
import java.util.*;

/** Derives display-only timestamps from actual Workwise sessions, including active sessions. */
final class ProductionWorkTimerTimes {
    record Key(UUID taskId, UUID userId) {}
    record Session(OffsetDateTime start, OffsetDateTime end, boolean completed) {}
    record Times(OffsetDateTime start, OffsetDateTime end) {}

    static Times fromSessions(List<Session> sessions) {
        if (sessions == null || sessions.isEmpty()) return null;
        var first = sessions.stream().map(Session::start).filter(Objects::nonNull)
            .min(Comparator.comparing(OffsetDateTime::toInstant)).orElse(null);
        if (first == null) return null;
        // Open, malformed or reopened sessions cannot prove final completion.
        if (sessions.stream().anyMatch(s -> s.start() == null || s.end() == null || s.end().isBefore(s.start()))) return new Times(first, null);
        var latest = sessions.stream().max(Comparator.comparing(s -> s.end().toInstant())).orElseThrow();
        if (!latest.completed() || sessions.stream().anyMatch(s -> !s.completed() && !s.end().isBefore(latest.end()))) return new Times(first, null);
        return new Times(first, latest.end());
    }

    static Map<Key, Times> index(List<Object[]> rows) {
        Map<Key, List<Session>> grouped = new HashMap<>();
        for (Object[] r : rows) {
            Key k = new Key((UUID) r[0], (UUID) r[1]);
            grouped.computeIfAbsent(k, ignored -> new ArrayList<>()).add(new Session((OffsetDateTime) r[2], (OffsetDateTime) r[3], Boolean.TRUE.equals(r[4]) && "FINISH".equals(r[5])));
        }
        Map<Key, Times> result = new HashMap<>();
        grouped.forEach((k, sessions) -> { Times times = fromSessions(sessions); if (times != null) result.put(k, times); });
        return result;
    }

    static Times combine(List<Times> members) {
        var first = members.stream().filter(Objects::nonNull).map(Times::start).filter(Objects::nonNull)
            .min(Comparator.comparing(OffsetDateTime::toInstant)).orElse(null);
        if (first == null) return null;
        var end = members.stream().anyMatch(m -> m == null || m.start() == null || m.end() == null) ? null :
            members.stream().map(Times::end).max(Comparator.comparing(OffsetDateTime::toInstant)).orElse(null);
        return new Times(first, end);
    }
}
