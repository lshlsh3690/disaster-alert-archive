-- 일일 채점을 과병합·과소병합 건수 전용으로 되살린다.
--
-- agreement_* : 판사 일치율을 더는 저장하지 않는다. 판사 v1·v2 로 채점한 옛 행에만 값이 있고, 엔티티가 매핑하지 않는 새 행은 비어 있다.
--               옛 행의 값은 그대로 둔다.
-- candidate_pair_count : 표본으로 줄이기 전의 판정 대상 쌍 수. 하루 판정 쌍에 상한(300)을 두어, 넘는 날은 pair_count(판정한 쌍 수)보다 크다.
--                        이 컬럼 전의 옛 행은 NULL 이다.
ALTER TABLE clustering_daily_score
    ALTER COLUMN agreement_same_num DROP NOT NULL,
    ALTER COLUMN agreement_same_den DROP NOT NULL,
    ALTER COLUMN agreement_diff_num DROP NOT NULL,
    ALTER COLUMN agreement_diff_den DROP NOT NULL,
    ADD COLUMN candidate_pair_count INT;
