package com.specialweek.comment;

import com.specialweek.comment.CommentModels.Event;
import com.specialweek.comment.CommentModels.PendingEvent;
import com.specialweek.comment.CommentModels.Row;
import com.specialweek.comment.CommentModels.Subject;
import com.specialweek.comment.CommentModels.Target;
import com.specialweek.comment.mapper.CommentMapper;
import com.specialweek.counter.service.CounterService;
import com.specialweek.work.service.WorkDetailService;
import com.specialweek.work.service.WorkFeedService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommentEventsTest {
    private final CommentMapper mapper = mock(CommentMapper.class);
    private final CommentCache cache = mock(CommentCache.class);
    private final WorkDetailService detail = mock(WorkDetailService.class);
    private final WorkFeedService feed = mock(WorkFeedService.class);
    private final CounterService counters = mock(CounterService.class);
    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private final Queue<Runnable> jobs = new ArrayDeque<>();
    private final Queue<Runnable> retries = new ArrayDeque<>();
    private final Event deletion = new Event(12, 8, Target.VIDEO, 4, 0, 5, "DELETED");
    private TransactionTemplate tx;
    private CommentEvents events;

    @BeforeEach
    void setUp() throws SQLException {
        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenReturn(mock(Connection.class));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        CommentEventTasks tasks = new CommentEventTasks(mapper, jobs::add, scheduler);
        events = new CommentEvents(mapper, cache, detail, feed, counters, tx, tasks);
        when(mapper.event(any())).thenAnswer(call -> {
            call.getArgument(0, PendingEvent.class).setId(12);
            return 1;
        });
        when(mapper.lockEvent(12)).thenReturn(deletion);
        when(scheduler.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(call -> {
            retries.add(call.getArgument(0));
            return null;
        });
    }

    @Test
    void dispatchesOnlyTheCommittedId() {
        tx.executeWithoutResult(status -> {
            events.record(8, 0, 5, "DELETED");
            assertTrue(jobs.isEmpty());
        });
        verifyNoInteractions(cache, detail, feed);
        jobs.remove().run();
        var order = inOrder(mapper, cache, detail, feed);
        order.verify(mapper).lockEvent(12);
        order.verify(cache).refresh(deletion);
        order.verify(detail).invalidate(4);
        order.verify(feed).invalidateCache(4);
        order.verify(feed).contentsChanged();
        order.verify(mapper).ack(12);
        verify(mapper, never()).pendingIds(anyLong(), anyInt());
        assertTrue(jobs.isEmpty());
        verifyNoInteractions(scheduler);
    }

    @Test
    void rollbackAndMissingGeneratedIdNeverDispatch() {
        tx.executeWithoutResult(status -> {
            events.record(8, 0, 5, "DELETED");
            status.setRollbackOnly();
        });
        doReturn(1).when(mapper).event(any());
        assertThrows(IllegalStateException.class, () ->
                tx.executeWithoutResult(status -> events.record(8, 0, 5, "DELETED")));
        assertTrue(jobs.isEmpty());
        verifyNoInteractions(cache, detail, feed, scheduler);
    }

    @Test
    void recoveryContinuesAfterFailureAndRetriesOnlyThatId() {
        Event product = new Event(13, 9, Target.PRODUCT, 6, 0, 7, "CREATED");
        when(mapper.pendingIds(0, 100)).thenReturn(List.of(12L, 13L));
        when(mapper.lockEvent(13)).thenReturn(product);
        doThrow(new IllegalStateException("缓存暂不可用")).doNothing().when(cache).refresh(deletion);
        events.run(null);
        jobs.remove().run();
        verify(mapper, never()).ack(12);
        verify(cache).refresh(product);
        verify(mapper).ack(13);
        verifyNoInteractions(detail, feed);
        retries.remove().run();
        jobs.remove().run();
        verify(mapper).ack(12);
        verify(mapper).pendingIds(anyLong(), anyInt());
        assertTrue(retries.isEmpty());
    }

    @Test
    void recoveryPagesByIdAndSkipsEventsAlreadyConsumed() {
        when(mapper.pendingIds(0, 100)).thenReturn(LongStream.rangeClosed(1, 100).boxed().toList());
        when(mapper.pendingIds(100, 100)).thenReturn(List.of(103L));
        events.run(null);
        jobs.remove().run();
        verify(mapper).lockEvent(103);
        verify(mapper, never()).ack(103);
        verify(mapper, times(2)).pendingIds(anyLong(), eq(100));
        verify(cache).refresh(deletion);
        assertTrue(jobs.isEmpty());
        verifyNoInteractions(scheduler);
    }

    @Test
    void authorSyncSchedulesItsFollowUpAfterCommit() {
        when(mapper.pendingIds(0, 100)).thenReturn(List.of(11L));
        when(mapper.lockEvent(11)).thenReturn(new Event(11, 8, Target.VIDEO, 4, 0, 5, "AUTHOR_SYNC"));
        Event liked = new Event(12, 8, Target.VIDEO, 4, 0, 5, "AUTHOR_LIKE");
        when(mapper.lockEvent(12)).thenReturn(liked);
        when(mapper.lockSubject(8)).thenReturn(new Subject(8, Target.VIDEO, 4, 3, 1, 1, 0, 1));
        when(mapper.row(8, 5)).thenReturn(new Row(5, 9, "user", null, null, 0, 0, 1, 0, false, 0, null, 0, "hello"));
        when(counters.isLiked("comment", "5", 3)).thenReturn(true);
        events.run(null);
        jobs.remove().run();
        verify(mapper).flag(5, CommentModels.AUTHOR_LIKED, true);
        verify(mapper).ack(11);
        verifyNoInteractions(cache);
        jobs.remove().run();
        verify(cache).refresh(liked);
        verify(mapper).ack(12);
        verifyNoInteractions(detail, feed, scheduler);
    }

    @Test
    void permanentFailureStopsRetryingAndKeepsTheRow() {
        doThrow(new IllegalStateException("缓存不可用")).when(cache).refresh(deletion);
        tx.executeWithoutResult(status -> events.record(8, 0, 5, "DELETED"));
        jobs.remove().run();
        for (int i = 0; i < 3; i++) {
            retries.remove().run();
            jobs.remove().run();
        }
        verify(mapper, times(4)).lockEvent(12);
        verify(mapper, never()).ack(12);
        assertTrue(retries.isEmpty());
        assertTrue(jobs.isEmpty());
    }
}
