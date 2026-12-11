package com.disaster.alert.alertapi.domain.event.evaluation;

import com.disaster.alert.alertapi.domain.event.repository.EvaluationLabelRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 평가 도구가 정답 라벨을 못 얻으면 채점하지 않고 멈추는지 확인한다.
 * DB·Spring 없이 의존성을 목으로 두고 도구를 직접 만든다.
 */
class EvaluationRunToolTest {

    private final EvaluationLabelRepository labelRepository = mock(EvaluationLabelRepository.class);
    private final EvaluationRunTool tool = new EvaluationRunTool(mock(AssignmentReader.class), mock(RecheckRunner.class),
            labelRepository, mock(ConfigurableApplicationContext.class));

    @Test
    void 평가_셋_이름이_없으면_멈춘다() {
        assertThatThrownBy(() -> tool.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--eval.dataset");
    }

    @Test
    void 평가_셋에_라벨이_없으면_멈춘다() {
        when(labelRepository.findByDatasetOrderByIdAsc("empty")).thenReturn(List.of());

        assertThatThrownBy(() -> tool.run(new DefaultApplicationArguments("--eval.dataset=empty")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }
}
