-- 저장된 분류를 alert_kind_label 의 stored 셋으로 옮겨 담는다. 평가 사본 DB 에서만 실행한다(쓰기).
-- 2026년 발송분을 (유형, 저장 분류) 칸마다 md5(id) 순서로 최대 12건. id 상한은 다시 담아도 같은 표본이 나오게 하려는 것이다.
BEGIN;
DELETE FROM alert_kind_label WHERE dataset = 'stored';
INSERT INTO alert_kind_label (dataset, disaster_alert_id, label)
SELECT 'stored', disaster_alert_id, CASE alert_kind WHEN 'INCIDENT' THEN '사건' ELSE '비사건' END
FROM (SELECT disaster_alert_id, alert_kind,
             row_number() OVER (PARTITION BY disaster_type, alert_kind
                                ORDER BY md5(disaster_alert_id::text)) AS rn
      FROM disaster_alert
      WHERE alert_kind IS NOT NULL AND message IS NOT NULL
        AND created_at >= '2026-01-01' AND disaster_alert_id <= 175574) t
WHERE rn <= 12;
COMMIT;
