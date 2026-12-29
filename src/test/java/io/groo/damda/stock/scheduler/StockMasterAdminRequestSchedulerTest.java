package io.groo.damda.stock.scheduler;

import io.groo.damda.stock.service.StockMasterAdminRequestProcessor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class StockMasterAdminRequestSchedulerTest {

    @Mock private StockMasterAdminRequestProcessor processor;
    @InjectMocks private StockMasterAdminRequestScheduler scheduler;

    @Test
    @DisplayName("주기마다 요청 처리를 한 번 돌린다")
    void processesOnce() {
        scheduler.process();

        verify(processor).processPending();
    }

    @Test
    @DisplayName("처리 예외는 삼킨다 — 다음 주기가 다시 돈다")
    void swallowsErrors() {
        willThrow(new IllegalStateException("DB 끊김")).given(processor).processPending();

        assertThatCode(scheduler::process).doesNotThrowAnyException();
    }
}
