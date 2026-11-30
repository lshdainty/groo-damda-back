package io.groo.damda.assistant.scheduler;

import io.groo.damda.assistant.service.AssistantHistoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AssistantHistoryPurgeSchedulerTest {

    @Test
    @DisplayName("90일 삭제 — 서비스가 준 기준 시각으로 지우고, 실패해도 예외를 밖으로 내지 않는다(다음 날 다시)")
    void purgesWithTheServiceCutoffAndSwallowsFailures() {
        AssistantHistoryService history = mock(AssistantHistoryService.class);
        LocalDateTime cutoff = LocalDateTime.of(2026, 9, 1, 0, 0);
        given(history.purgeCutoff()).willReturn(cutoff);
        given(history.purgeIdleBefore(cutoff)).willReturn(3);
        AssistantHistoryPurgeScheduler scheduler = new AssistantHistoryPurgeScheduler(history);

        scheduler.purge();
        verify(history).purgeIdleBefore(cutoff);

        given(history.purgeIdleBefore(cutoff)).willThrow(new IllegalStateException("db down"));
        assertThatCode(scheduler::purge).doesNotThrowAnyException();
    }
}
