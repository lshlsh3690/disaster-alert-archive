package com.disaster.alert.alertapi.domain.event.service;

import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;
import com.disaster.alert.alertapi.domain.event.model.MergeMethod;
import com.disaster.alert.alertapi.domain.event.repository.AlertEmbeddingRepository;
import com.disaster.alert.alertapi.domain.event.repository.DisasterEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EventClusteringServiceFireLocationTest {

    private static final String GEOJE_REGION = "4831000000";
    private static final long EVENT_ID = 47189L;

    @Mock EmbeddingModel embeddingModel;
    @Mock DisasterAlertRepository disasterAlertRepository;
    @Mock DisasterEventRepository disasterEventRepository;
    @Mock AlertEmbeddingRepository alertEmbeddingRepository;
    @Mock EventLLMDecisionService llmDecisionService;

    EventClusteringService service;

    @BeforeEach
    void setUp() {
        service = new EventClusteringService(embeddingModel, disasterAlertRepository, disasterEventRepository,
                alertEmbeddingRepository, llmDecisionService);
        ReflectionTestUtils.setField(service, "candidateWindowHours", 168);
        ReflectionTestUtils.setField(service, "maxRegionSpan", 10);
        ReflectionTestUtils.setField(service, "nationwideSidoSpan", 8);
        ReflectionTestUtils.setField(service, "personWindowHours", 336);
        ReflectionTestUtils.setField(service, "llmFallbackDistanceCeil", 0.40);
        ReflectionTestUtils.setField(service, "accidentTypesCsv", "기타,화재,산불,붕괴");
        ReflectionTestUtils.setField(service, "animalKeywords", "탈출|출몰|멧돼지|들개|늑대");
        ReflectionTestUtils.setField(service, "globalTypesCsv", "태풍");
        ReflectionTestUtils.setField(service, "globalWindowHours", 168);
        ReflectionTestUtils.setField(service, "regionalTypesCsv", "산불:336,산사태:168,홍수:168");
        ReflectionTestUtils.setField(service, "sustainedTypesCsv", "");
        ReflectionTestUtils.setField(service, "adjacentWindowHours", 48);
        ReflectionTestUtils.setField(service, "adjacentMaxEventAgeHours", 72);

        when(disasterEventRepository.save(any(DisasterEvent.class))).thenAnswer(inv -> {
            DisasterEvent e = inv.getArgument(0);
            ReflectionTestUtils.setField(e, "id", 900L);
            return e;
        });
        when(alertEmbeddingRepository.findEmbeddingText(1L)).thenReturn("[0.1,0.2]");
    }

    private DisasterEvent givenFireEvent(String eventMessage) {
        LocalDateTime at = LocalDateTime.of(2024, 8, 13, 23, 11);
        DisasterAlert alert = DisasterAlert.builder()
                .sn(100L).message("대곶면 상마리 169번지 공장 화재 발생.")
                .createdAt(at.plusHours(10)).disasterType("화재").emergencyLevel(DisasterLevel.LEVEL_1).build();
        ReflectionTestUtils.setField(alert, "id", 1L);
        alert.addRegionCode(GEOJE_REGION);
        when(disasterAlertRepository.findById(1L)).thenReturn(Optional.of(alert));

        DisasterEvent event = DisasterEvent.builder()
                .primaryDisasterType("화재").firstAlertAt(at).lastAlertAt(at).alertCount(1).build();
        ReflectionTestUtils.setField(event, "id", EVENT_ID);
        when(disasterEventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(disasterEventRepository.findMessagesByEventId(EVENT_ID)).thenReturn(List.of(eventMessage));
        return event;
    }

    private void assertMergedIntoExisting() {
        ArgumentCaptor<DisasterAlert> saved = ArgumentCaptor.forClass(DisasterAlert.class);
        verify(disasterAlertRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEvent().getId()).isEqualTo(EVENT_ID);
    }

    private static List<Object[]> candidate(double distance) {
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[]{EVENT_ID, distance});
        return rows;
    }

    private void sameRegion(double distance) {
        when(disasterEventRepository.findTopCandidates(anyString(), any(String[].class), any(LocalDateTime.class), any(String[].class)))
                .thenReturn(candidate(distance));
    }

    @Test
    @DisplayName("바로 병합 거리 이내(0.10)여도 번지가 다른 화재면 새 이벤트를 만든다")
    void embeddingMergeBlocked() {
        givenFireEvent("통진읍 옹정리 325-13 인근 화재");
        sameRegion(0.10);

        service.clusterNewAlert(1L);

        verify(disasterEventRepository).save(any(DisasterEvent.class));
    }

    @Test
    @DisplayName("번지가 다른 화재 후보는 LLM 에 묻지 않는다")
    void llmFallbackBlocked() {
        givenFireEvent("통진읍 옹정리 325-13 인근 화재");
        sameRegion(0.30);
        when(llmDecisionService.pickSameGeneralIncident(anyString(), anyList())).thenReturn(0);

        service.clusterNewAlert(1L);

        verify(llmDecisionService, never()).pickSameGeneralIncident(anyString(), anyList());
        verify(disasterEventRepository).save(any(DisasterEvent.class));
    }

    @Test
    @DisplayName("인접 시군구 후보도 번지가 다르면 붙이지 않는다")
    void adjacentMergeBlocked() {
        givenFireEvent("통진읍 옹정리 325-13 인근 화재");
        when(disasterEventRepository.findTopAdjacentCandidates(anyString(), any(String[].class), any(LocalDateTime.class), any(String[].class)))
                .thenReturn(candidate(0.10));

        service.clusterNewAlert(1L);

        verify(disasterEventRepository).save(any(DisasterEvent.class));
    }

    @Test
    @DisplayName("장소가 같으면 지금처럼 병합한다")
    void sameSpotStillMerges() {
        givenFireEvent("대곶면 상마리 169 화재 발생");
        sameRegion(0.10);

        service.clusterNewAlert(1L);

        verify(disasterEventRepository, never()).save(any(DisasterEvent.class));
        assertMergedIntoExisting();
    }

    @Test
    @DisplayName("화재가 아닌 알림은 장소 비교용 본문 조회를 하지 않는다")
    void nonFireAlertDoesNotLoadEventMessages() {
        givenFireEvent("통진읍 옹정리 325-13 인근 화재");
        DisasterAlert water = DisasterAlert.builder()
                .sn(101L).message("상마리 169 단수").createdAt(LocalDateTime.of(2024, 8, 14, 9, 0))
                .disasterType("수도").emergencyLevel(DisasterLevel.LEVEL_1).build();
        ReflectionTestUtils.setField(water, "id", 1L);
        water.addRegionCode(GEOJE_REGION);
        when(disasterAlertRepository.findById(1L)).thenReturn(Optional.of(water));
        sameRegion(0.10);

        service.clusterNewAlert(1L);

        verify(disasterEventRepository, never()).findMessagesByEventId(any());
    }

    @Test
    @DisplayName("이벤트의 마지막 알림에서 1시간 이내면 번지가 달라도 병합한다")
    void mergesDifferentSpotWithinAnHour() {
        DisasterEvent event = givenFireEvent("통진읍 옹정리 325-13 인근 화재");
        ReflectionTestUtils.setField(event, "lastAlertAt", LocalDateTime.of(2024, 8, 14, 8, 41));
        sameRegion(0.10);

        service.clusterNewAlert(1L);

        verify(disasterEventRepository, never()).save(any(DisasterEvent.class));
        assertMergedIntoExisting();
    }
}
