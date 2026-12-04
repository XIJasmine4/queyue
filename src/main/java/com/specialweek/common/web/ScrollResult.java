package com.specialweek.common.web;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @author specialweek
 * @since 2026-08-15
 */
@Data
public class ScrollResult {
    private List<?> list;
    private LocalDateTime cursorTime;
    private Long cursorId;
    private boolean hasMore;
}
