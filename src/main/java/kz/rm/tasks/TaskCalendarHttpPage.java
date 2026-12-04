package kz.rm.tasks;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TaskCalendarHttpPage(Instant evaluatedAt, TaskCalendarQueryService.AppliedFilter appliedFilter,
                                   List<TaskCalendarQueryService.Item> items, boolean hasMore, Cursor nextCursor) {
    public record Cursor(Instant lastDate, UUID lastTaskId) {}

    static TaskCalendarHttpPage from(TaskCalendarQueryService.Page page) {
        var next = page.nextCursor();
        return new TaskCalendarHttpPage(page.evaluatedAt(), page.appliedFilter(), page.items(), page.hasMore(),
                next == null ? null : new Cursor(next.lastDate(), next.lastTaskId()));
    }
}
