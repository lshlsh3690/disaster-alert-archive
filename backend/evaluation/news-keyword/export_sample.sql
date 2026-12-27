-- 기타 유형 사건 30건의 문자 본문(사건당 서로 다른 본문 앞 3건). 읽기만 한다. 사람을 찾는 사건은 뺀다.
BEGIN READ ONLY;
SELECT json_agg(json_build_object('id', id, 'bodies', bodies) ORDER BY id)
FROM (SELECT e.id,
             (SELECT json_agg(message ORDER BY first_id)
              FROM (SELECT message, min(disaster_alert_id) AS first_id FROM disaster_alert
                    WHERE event_id = e.id GROUP BY message ORDER BY first_id LIMIT 3) m) AS bodies
      FROM disaster_events e
      WHERE e.primary_disaster_type IN ('기타', 'UNKNOWN', 'etc')
        AND e.first_alert_at >= '2026-01-01' AND e.first_alert_at < '2026-12-27'
        AND NOT EXISTS (SELECT 1 FROM disaster_alert a WHERE a.event_id = e.id
                        AND a.message ~ '실종|찾습니다|배회')
      ORDER BY md5(e.id::text) LIMIT 30) t;
COMMIT;
