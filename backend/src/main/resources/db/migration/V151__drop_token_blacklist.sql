-- 블랙리스트는 refresh token 이 access token 처럼 쓰이는 것을 막는 용도뿐이었다.
-- 필터가 access token 만 받게 되어 필요 없다. 폐기한 refresh token 은 refresh_token 의 저장값 비교에서 거부된다.
DROP TABLE token_blacklist;
