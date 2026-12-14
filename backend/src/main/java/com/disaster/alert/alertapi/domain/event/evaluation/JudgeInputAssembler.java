package com.disaster.alert.alertapi.domain.event.evaluation;

import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeAlert;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeInput;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 알림 두 건을 판사({@code ClusteringJudge}) 입력으로 조립한다. 운영 일일 채점이 쓴다.
 *
 * <p>입력은 두 알림의 값과 규칙으로 계산한 사실뿐이다. 이벤트 배정은 넣지 않는다({@link JudgeInput} 에 그런 필드가 없다).
 */
@Component
@RequiredArgsConstructor
public class JudgeInputAssembler {

    private final AssignmentReader assignmentReader;
    private final PlaceDirectoryLoader placeDirectoryLoader;

    /**
     * 채점 하루에서 쓸 조립기를 연다. 법정동·이웃 표와 지역 이름 표는 수백 행을 읽는
     * 조회라 실행마다 한 번만 읽어 {@link Session} 에 쥐어 둔다.
     */
    public Session open() {
        return new Session(new AlertPlaceFacts(placeDirectoryLoader.load()), assignmentReader.findSigunguNames());
    }

    /**
     * 알림의 수신 시군구 코드를 판사가 보는 지역 이름으로 바꾼다. 이름 표에 없는 코드는 코드 그대로 둔다(이름을 지어내지 않는다).
     * <p>예: ["41590", "99999"] → ["경기도 화성시", "99999"]
     */
    public static List<String> regionNames(AlertSnapshot alert, Map<String, String> sigunguNames) {
        return alert.sigunguCodes().stream().map(code -> sigunguNames.getOrDefault(code, code)).toList();
    }

    /** 이름 표와 사실 계산기를 쥔 채 쌍마다 판사 입력을 만든다. 읽기만 하므로 상태가 변하지 않는다. */
    public static final class Session {
        private final AlertPlaceFacts facts;
        private final Map<String, String> regionNames;

        private Session(AlertPlaceFacts facts, Map<String, String> regionNames) {
            this.facts = facts;
            this.regionNames = regionNames;
        }

        /** 판사 입력: 두 알림의 값 + 규칙으로 계산한 사실. */
        public JudgeInput toInput(AlertSnapshot first, AlertSnapshot second) {
            return new JudgeInput(judgeAlert(first), judgeAlert(second), facts.compare(first, second));
        }

        private JudgeAlert judgeAlert(AlertSnapshot s) {
            return new JudgeAlert(s.sentAt(), s.type(), regionNames(s, regionNames), s.message(), facts.analyze(s));
        }
    }
}
