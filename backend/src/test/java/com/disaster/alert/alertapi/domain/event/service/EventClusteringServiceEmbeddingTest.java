package com.disaster.alert.alertapi.domain.event.service;

import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;
import com.disaster.alert.alertapi.domain.event.repository.AlertEmbeddingRepository;
import com.disaster.alert.alertapi.domain.event.repository.DisasterEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 임베딩 서버로 나가는 입력(지시문 + 본문)과 임베딩 서버 실패 때의 동작을 확인한다(순수 Mockito, DB·서버 없음).
 * <p>예: 본문 "도로 통제" → 서버 입력은 instruction.txt 바이트 + "도로 통제" 바이트, 서버 400 → 그 알림만 미배정
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EventClusteringServiceEmbeddingTest {

    /** 실제 지시문 파일. 과거 알림의 벡터도 이 파일 + 본문으로 만들었다. */
    private static final Path INSTRUCTION_FILE = Path.of("src/main/resources/embedding/instruction.txt");
    private static final String REGION = "1114000000";
    private static final float[] VECTOR = {0.1f, 0.2f};

    @Mock EmbeddingModel embeddingModel;
    @Mock DisasterAlertRepository disasterAlertRepository;
    @Mock DisasterEventRepository disasterEventRepository;
    @Mock AlertEmbeddingRepository alertEmbeddingRepository;
    @Mock EventLLMDecisionService llmDecisionService;

    EventClusteringService service;
    LocalDateTime now = LocalDateTime.of(2026, 12, 7, 9, 0);

    @BeforeEach
    void setUp() {
        service = new EventClusteringService(embeddingModel, disasterAlertRepository, disasterEventRepository,
                alertEmbeddingRepository, llmDecisionService);
        ReflectionTestUtils.setField(service, "candidateWindowHours", 168);
        ReflectionTestUtils.setField(service, "maxRegionSpan", 10);
        ReflectionTestUtils.setField(service, "nationwideSidoSpan", 8);
        ReflectionTestUtils.setField(service, "personWindowHours", 336);
        ReflectionTestUtils.setField(service, "llmFallbackDistanceCeil", 0.361);
        ReflectionTestUtils.setField(service, "accidentTypesCsv", "기타,화재,산불,붕괴,교통사고,교통통제");
        ReflectionTestUtils.setField(service, "animalKeywords", "탈출|출몰|멧돼지|들개|늑대");
        ReflectionTestUtils.setField(service, "globalTypesCsv", "태풍");
        ReflectionTestUtils.setField(service, "globalWindowHours", 168);
        ReflectionTestUtils.setField(service, "regionalTypesCsv", "산불:168");
        ReflectionTestUtils.setField(service, "regionalAdjacentTypesCsv", "산불");
        ReflectionTestUtils.setField(service, "regionalAdjacentWindowHours", 24);
        ReflectionTestUtils.setField(service, "sustainedTypesCsv", "폭염,한파,대설,강풍,가축질병");
        ReflectionTestUtils.setField(service, "sustainedWindowHours", 168);
        ReflectionTestUtils.setField(service, "adjacentWindowHours", 48);
        ReflectionTestUtils.setField(service, "adjacentMaxEventAgeHours", 72);

        when(disasterEventRepository.save(any(DisasterEvent.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    /** 저장된 임베딩이 없는 알림을 만들어 조회되게 한다. 지역이 있으면 시군구 하나에 붙인다. */
    private DisasterAlert givenAlert(long id, String type, String message) {
        DisasterAlert alert = DisasterAlert.builder().sn(100L + id).message(message).createdAt(now.plusMinutes(id))
                .disasterType(type).emergencyLevel(DisasterLevel.LEVEL_1).build();
        ReflectionTestUtils.setField(alert, "id", id);
        alert.addRegionCode(REGION);
        when(disasterAlertRepository.findById(id)).thenReturn(Optional.of(alert));
        when(alertEmbeddingRepository.findEmbeddingText(id)).thenReturn(null);
        return alert;
    }

    /** 파일 바이트 뒤에 본문 UTF-8 바이트를 이어 붙인다 — 채우기 스크립트가 서버에 보낸 것과 같은 바이트. */
    private static byte[] instructionThen(String message) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(Files.readAllBytes(INSTRUCTION_FILE));
        out.write(message.getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    /** 임베딩 서버에 한 번 보낸 입력 목록을 꺼낸다. */
    @SuppressWarnings("unchecked")
    private List<String> sentInputs() {
        ArgumentCaptor<List<String>> inputs = ArgumentCaptor.forClass(List.class);
        verify(embeddingModel).embed(inputs.capture());
        return inputs.getValue();
    }

    @Test
    @DisplayName("지시문 파일은 다듬지 않은 바이트 그대로다 — 끝이 'Query: '(공백 포함)이고 마지막 줄바꿈·CR 이 없다")
    void instructionFileIsUntrimmed() throws IOException {
        String text = new String(Files.readAllBytes(INSTRUCTION_FILE), StandardCharsets.UTF_8);

        assertThat(text).startsWith("Instruct: ").endsWith("\nQuery: ").doesNotContain("\r");
    }

    @Test
    @DisplayName("임베딩 경로: 서버로 가는 입력은 지시문 파일 바이트 + 본문 바이트 하나다")
    void embeddingPath_sendsInstructionBytesThenMessage() throws IOException {
        String message = "○○구 △△사거리 차량 화재로 양방향 통제 중. 우회 바랍니다.";
        givenAlert(1L, "교통통제", message);
        when(embeddingModel.embed(anyList())).thenReturn(List.of(VECTOR));

        service.clusterNewAlert(1L);

        List<String> inputs = sentInputs();
        assertThat(inputs).hasSize(1);
        assertThat(inputs.get(0).getBytes(StandardCharsets.UTF_8)).isEqualTo(instructionThen(message));
        verify(alertEmbeddingRepository).updateEmbedding(1L, "[0.100000,0.200000]");
    }

    @Test
    @DisplayName("지역 한정 규칙 병합 경로(임베딩 저장만): 서버로 가는 입력도 지시문 + 본문이다")
    void regionalRulePath_sendsInstructionThenMessage() throws IOException {
        String message = "○○면 야산 산불 발생. 인근 주민은 대피 바랍니다.";
        givenAlert(1L, "산불", message);
        when(embeddingModel.embed(anyList())).thenReturn(List.of(VECTOR));
        DisasterEvent fire = DisasterEvent.builder().id(55L).primaryDisasterType("산불")
                .firstAlertAt(now.minusHours(10)).lastAlertAt(now.minusHours(2)).alertCount(3).build();
        when(disasterEventRepository.findRegionalTypeMergeTarget(anyString(), any(String[].class), any(LocalDateTime.class)))
                .thenReturn(Optional.of(55L));
        when(disasterEventRepository.findById(55L)).thenReturn(Optional.of(fire));

        service.clusterNewAlert(1L);

        assertThat(sentInputs().get(0).getBytes(StandardCharsets.UTF_8)).isEqualTo(instructionThen(message));
    }

    @Test
    @DisplayName("묶음 저장(storeEmbeddings): 본문마다 지시문을 붙여 한 번에 보내고, 돌아온 순서대로 알림에 저장한다")
    void batch_prefixesEachMessageAndStoresInOrder() throws IOException {
        List<String> messages = List.of("첫 번째 본문", "두 번째 본문");
        when(embeddingModel.embed(anyList())).thenReturn(List.of(new float[]{0.1f, 0.2f}, new float[]{0.3f, 0.4f}));

        int stored = service.storeEmbeddings(List.of(10L, 20L), messages);

        List<String> inputs = sentInputs();
        assertThat(inputs).hasSize(2);
        assertThat(inputs.get(0).getBytes(StandardCharsets.UTF_8)).isEqualTo(instructionThen("첫 번째 본문"));
        assertThat(inputs.get(1).getBytes(StandardCharsets.UTF_8)).isEqualTo(instructionThen("두 번째 본문"));
        assertThat(stored).isEqualTo(2);
        verify(alertEmbeddingRepository).updateEmbedding(10L, "[0.100000,0.200000]");
        verify(alertEmbeddingRepository).updateEmbedding(20L, "[0.300000,0.400000]");
    }

    /** 임베딩 서버 실패 두 가지(2026-12-07 실제 llama.cpp 에서 본 예외와 문구): 입력이 4096토큰을 넘을 때의 400, 읽기 시간 초과. 둘 다 재시도하지 않는다. */
    static Stream<Arguments> embeddingServerFailures() {
        return Stream.of(
                Arguments.of(new NonTransientAiException("HTTP 400 - {\"error\":{\"code\":400,\"message\":\"request (18222 tokens) "
                        + "exceeds the available context size (4096 tokens), try increasing it\",\"type\":\"exceed_context_size_error\"}}")),
                Arguments.of(new ResourceAccessException(
                        "I/O error on POST request for \"http://llama:8080/v1/embeddings\": Read timed out")));
    }

    @ParameterizedTest
    @MethodSource("embeddingServerFailures")
    @DisplayName("임베딩 서버가 실패하면 그 알림만 미배정·임베딩 없음으로 남고, 다음 알림은 평소대로 묶인다")
    void embeddingServerFailure_leavesAlertUnassignedAndNextAlertClusters(RuntimeException failure) {
        DisasterAlert failed = givenAlert(1L, "교통통제", "본문이 4096토큰을 넘는 알림");
        DisasterAlert next = givenAlert(2L, "교통통제", "다음 알림 본문");
        when(embeddingModel.embed(anyList())).thenThrow(failure).thenReturn(List.of(VECTOR));

        service.clusterNewAlert(1L);   // 예외가 밖으로 나오면 수집 루프의 다음 알림 처리가 이 테스트에서 실패로 드러난다
        service.clusterNewAlert(2L);

        assertThat(failed.getEventId()).as("실패한 알림은 이벤트에 들지 않는다").isNull();
        verify(alertEmbeddingRepository, never()).updateEmbedding(eq(1L), anyString());
        assertThat(next.getEvent()).as("다음 알림은 새 이벤트로 묶인다").isNotNull();
        verify(alertEmbeddingRepository).updateEmbedding(2L, "[0.100000,0.200000]");
        verify(disasterEventRepository, times(1)).save(any(DisasterEvent.class));
    }
}
