package com.specialweek.comment;

import com.specialweek.comment.CommentModels.*;
import com.specialweek.comment.mapper.CommentMapper;
import com.specialweek.counter.service.CounterService;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class CommentLikeTest {
    private final CommentMapper mapper = mock(CommentMapper.class);
    private final CommentEvents events = mock(CommentEvents.class);
    private final CounterService counters = mock(CounterService.class);
    private final CommentService service = new CommentService(mapper, events, counters);

    private void reply(int flags, long likes) {
        Subject subject = new Subject(1, Target.VIDEO, 2, 3, 2, 1, 0, 1);
        when(mapper.owner(Target.VIDEO, 2, true)).thenReturn(3L);
        when(mapper.subject(Target.VIDEO, 2)).thenReturn(subject);
        when(mapper.lockSubject(1)).thenReturn(subject);
        when(mapper.row(1, 5)).thenReturn(new Row(5, 6, "用户", null, null, 4, 4,
                0, 0, false, flags, null, 0, "回复"));
        when(counters.getCounts("comment", "5", List.of("like"))).thenReturn(Map.of("like", likes));
    }

    @Test
    void authorLikeReturnsCurrentCountAndBadge() {
        reply(0, 8);
        assertEquals(new LikeResult(true, true, 8), service.like(Target.VIDEO, 2, 3, 5, true));
        verify(counters).like("comment", "5", 3);
        verify(events).record(1, 4, 5, "AUTHOR_LIKE");
    }

    @Test
    void viewerUnlikeKeepsAuthorBadge() {
        reply(CommentModels.AUTHOR_LIKED, 7);
        assertEquals(new LikeResult(false, true, 7), service.like(Target.VIDEO, 2, 9, 5, false));
        verify(counters).unlike("comment", "5", 9);
        verifyNoInteractions(events);
    }
}
