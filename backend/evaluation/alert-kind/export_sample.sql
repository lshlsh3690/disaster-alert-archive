-- 저장된 분류를 AlertKindEvalTool 의 라벨 파일 형식으로 뽑는다. 읽기만 한다. 본문은 담지 않는다.
-- 2026년 발송분을 (유형, 저장 분류) 칸마다 md5(id) 순서로 최대 12건. id 상한은 다시 뽑아도 같은 표본이 나오게 하려는 것이다.
BEGIN READ ONLY;
SELECT json_agg(json_build_object('id', disaster_alert_id,
                                  'label', CASE alert_kind WHEN 'INCIDENT' THEN '사건' ELSE '비사건' END)
                ORDER BY disaster_alert_id)
FROM (SELECT disaster_alert_id, alert_kind,
             row_number() OVER (PARTITION BY disaster_type, alert_kind
                                ORDER BY md5(disaster_alert_id::text)) AS rn
      FROM disaster_alert
      WHERE alert_kind IS NOT NULL AND message IS NOT NULL
        AND created_at >= '2026-01-01' AND disaster_alert_id <= 175574) t
WHERE rn <= 12;
COMMIT;
