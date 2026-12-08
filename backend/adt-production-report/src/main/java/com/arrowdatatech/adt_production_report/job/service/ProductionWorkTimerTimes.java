package com.arrowdatatech.adt_production_report.job.service;

import java.time.OffsetDateTime;
import java.util.*;

/** Derives display-only timestamps from actual completed Workwise sessions. */
final class ProductionWorkTimerTimes {
    record Key(UUID taskId, UUID userId) {}
    record Session(OffsetDateTime start, OffsetDateTime end, boolean completed) {}
    record Times(OffsetDateTime start, OffsetDateTime end) {}

    static Times fromSessions(List<Session> sessions) {
        if (sessions == null || sessions.isEmpty() || sessions.stream().anyMatch(s -> s.start() == null || s.end() == null || s.end().isBefore(s.start()))) return null;
        var latest = sessions.stream().max(Comparator.comparing(s -> s.end().toInstant())).orElseThrow();
        // A later stopped/reopened session must not reuse an earlier completion marker.
        if (!latest.completed() || sessions.stream().anyMatch(s -> !s.completed() && !s.end().isBefore(latest.end()))) return null;
        var first = sessions.stream().map(Session::start).min(Comparator.comparing(OffsetDateTime::toInstant)).orElseThrow();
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
        if (members.isEmpty() || members.stream().anyMatch(Objects::isNull)) return null;
        return new Times(members.stream().map(Times::start).min(Comparator.comparing(OffsetDateTime::toInstant)).orElseThrow(),
                         members.stream().map(Times::end).max(Comparator.comparing(OffsetDateTime::toInstant)).orElseThrow());
    }
}
