# 요청 병합의 동시성 제어 비교: ConcurrentHashMap 과 synchronized

처음 보는 사람도 따라올 수 있게 문제, 코드, 흐름, 실행 방법, 결과 순서로 정리했다.
측정일은 2026-11-29(처리량)와 2026-11-30(200ms 작업)이다.

> 이 문서의 비교 대상은 "요청 병합을 **어떤 방식으로 만드느냐**"다.
> 요청 병합이 **있고 없고**의 비교는 [PERF_TRANSLATION_COALESCING.md](PERF_TRANSLATION_COALESCING.md)에 있다.

## 1. 한 줄 요약

실제 작업(번역 API 호출)처럼 200ms 가 걸리면 두 방식의 차이는 보이지 않는다. 그래서 **`ConcurrentHashMap` 을 선택한다.**

## 2. 풀려는 문제

여러 사람이 같은 재난문자의 일본어 번역을 **동시에** 열면, 아무 장치가 없을 때 번역 API 를 사람 수만큼 부른다. 요금이 그만큼 든다.

```
[장치 없음]
요청1 ──▶ 번역 API 호출 ──▶ 결과
요청2 ──▶ 번역 API 호출 ──▶ 결과      같은 번역을 3번 산다
요청3 ──▶ 번역 API 호출 ──▶ 결과

[요청 병합]
요청1 ──▶ 번역 API 호출 ──────┬──▶ 결과
요청2 ──▶ (진행 중이네, 기다림) ─┼──▶ 같은 결과      1번만 산다
요청3 ──▶ (진행 중이네, 기다림) ─┴──▶ 같은 결과
```

이 장치가 `TranslationRequestCoalescer` 다. 영어로 single-flight 라고도 부른다.

가장 먼저 도착해 실제 작업을 하는 쪽을 **실행자**, 진행 중인 것을 보고 결과를 기다리는 쪽을 **합류자**라고 부른다. "같은 작업"인지는 **키**(알림 번호, 언어)로 가른다.

## 3. 코드는 어떻게 다른가

| 이름 | 한 줄 설명 | 파일 |
|---|---|---|
| **ConcurrentHashMap** | 여러 스레드가 함께 써도 안전한 `Map` 을 쓴 것 | `backend/src/main/.../global/translation/TranslationRequestCoalescer.java` |
| **synchronized** | 일반 `HashMap` 에 `synchronized` 로 문을 단 것 | `backend/src/test/.../global/translation/SynchronizedMapCoalescer.java` (비교용, 운영 jar 에는 안 들어감) |

아래 코드는 핵심만 남겼고, 주석은 설명용이다.

### ConcurrentHashMap

```java
private final ConcurrentHashMap<K, CompletableFuture<V>> inFlight = new ConcurrentHashMap<>();

public V coalesce(K key, Callable<V> work) throws Exception {
    CompletableFuture<V> myFuture = new CompletableFuture<>();       // 내 상자를 먼저 만든다
    CompletableFuture<V> existing = inFlight.putIfAbsent(key, myFuture); // 한 번에 "확인 + 등록"
    if (existing != null) {
        return existing.join();        // 합류자: 남의 상자를 기다림 (내 상자는 버려진다)
    }
    try {
        V result = work.call();        // 실행자: 작업
        myFuture.complete(result);     // 결과 담기
        return result;
    } catch (Throwable t) {
        myFuture.completeExceptionally(t); // 예외 담기
        throw t;
    } finally {
        inFlight.remove(key, myFuture);    // 지우기
    }
}
```

(합류자가 받은 예외의 포장을 벗기는 `catch` 는 생략했다.)

`CompletableFuture` 는 "나중에 결과가 담길 상자"다. `putIfAbsent` 하나가 "있는지 확인"과 "없으면 넣기"를 한 번에 해 주므로 잠금을 직접 쓰지 않는다.

### synchronized

```java
private final HashMap<K, CompletableFuture<V>> inFlight = new HashMap<>();  // 안전장치 없는 보관함

V coalesce(K key, Callable<V> work) throws Exception {
    CompletableFuture<V> myFuture = new CompletableFuture<>();
    CompletableFuture<V> existing;
    synchronized (inFlight) {                          // 문 닫기
        existing = inFlight.putIfAbsent(key, myFuture); // 확인 + 등록
    }                                                   // 문 열기
    if (existing != null) {
        return existing.join();        // 기다리는 동안에는 잠그지 않는다
    }
    try {
        V result = work.call();        // 작업하는 동안에도 잠그지 않는다
        myFuture.complete(result);
        return result;
    } catch (Throwable t) {
        myFuture.completeExceptionally(t);
        throw t;
    } finally {
        synchronized (inFlight) {
            inFlight.remove(key, myFuture);   // 지우기
        }
    }
}
```

ConcurrentHashMap 구현과 다른 것은 **보관함 종류와 `synchronized` 두 곳뿐**이다. 그래야 성능 차이를 잠금 방식 때문이라고 말할 수 있다.

`synchronized` 를 메서드 전체에 걸면 작업하는 수백 ms 동안 모든 키가 줄을 선다. 그렇게 짠 것과 비교하면 잠금 방식이 아니라 실수를 비교하게 되므로, 문 안에는 "확인 + 등록"과 "지우기"만 두었다.

### 차이 한눈에 보기

| | synchronized | ConcurrentHashMap |
|---|---|---|
| 보관함 | `HashMap` | `ConcurrentHashMap` |
| "확인 + 등록"을 안전하게 만드는 방법 | `synchronized` 블록 | `putIfAbsent` |
| 문(잠금)의 범위 | 보관함 전체에 하나 | 칸 단위 |
| 작업 실행 중 잠금 | 없음 | 없음 |

## 4. 흐름으로 이해하는 차이

서로 **다른** 번역 세 건이 동시에 들어온 상황이다.

```
synchronized: 문이 하나다. 키가 달라도 등록·삭제할 때는 줄을 선다.

스레드1 [등록]................[작업]......
스레드2  (대기)[등록].........[작업]......
스레드3  (대기)(대기)[등록]...[작업]......
         └─ 문 앞 대기 (BLOCKED)

ConcurrentHashMap: 칸이 나뉘어 있다. 다른 칸이면 동시에 등록한다.

스레드1 [등록]....[작업]......
스레드2 [등록]....[작업]......
스레드3 [등록]....[작업]......
```

`ConcurrentHashMap` 도 잠금이 아예 없는 것은 아니다. 빈 칸에는 잠금 없이 넣고, 차 있는 칸은 **그 칸만** 잠근다. 또 "몇 개 들어 있는지" 세는 내부 장부는 함께 갱신하므로, 다른 키라고 완전히 독립은 아니다.

작업 자체는 두 방식 모두 잠그지 않는다. 그래서 작업이 길면 앞의 짧은 줄서기는 티가 나지 않는다.

## 5. 실험 방법과 실행 방법

### 5-1. 실험 코드를 가져오기

실험 코드는 운영 코드에 섞지 않고 로컬 브랜치 `exp/coalescer-benchmark`(커밋 `0378bf38`)에 두었다. 원격에는 올리지 않았다. 측정은 그 직전 커밋 `32c7fc88` 에서 했고, 이후 변경은 구현 이름뿐이다.

synchronized 구현 파일만은 이 브랜치의 `src/test` 에도 가져왔다. 내용은 같고 패키지만 다르다. 아래 실험 명령(계약 테스트·JMH·200ms)은 여전히 실험 브랜치에서 돌려야 한다.

```bash
git worktree add C:/tmp/coalescer-bench exp/coalescer-benchmark
cd C:/tmp/coalescer-bench/backend
```

이미 `C:/tmp/arena-coalescer/candidate-3` 에 열려 있으면 그 폴더를 쓴다(같은 브랜치는 두 곳에 열 수 없다).

실험 코드에서 구현 이름은 `CONCURRENT_HASH_MAP` 과 `SYNCHRONIZED` 다. 실험에는 개선안(`IMPROVED`)도 들어 있어, 다시 돌리면 결과 파일에 함께 나온다.

### 5-2. 구현을 갈아 끼우는 방법

두 구현은 같은 모양(`coalesce(키, 작업)`)이라 실험 코드는 이름만 바꿔 같은 시험을 돌린다.

```java
return switch (this) {   // enum Impl
    case IMPROVED -> new IdealCoalescer<K, V>()::coalesce;                       // 개선안
    case SYNCHRONIZED -> new SynchronizedMapCoalescer<K, V>()::coalesce;
    case CONCURRENT_HASH_MAP -> new TranslationRequestCoalescer<K, V>()::coalesce;
};
```

키는 두 가지로 만든다.

- **같은 키(SAME):** 모든 호출이 알림 1번. 대부분 합류자가 된다.
- **다른 키(DISTINCT):** 호출자마다 알림 번호가 다르다. 모두 실행자가 된다.

### 5-3. 실험 세 가지

| 실험 | 알고 싶은 것 | 작업 내용 | 명령 |
|---|---|---|---|
| ① 계약 테스트 | 약속 4개를 지키는가 | 시험용 | `./gradlew coalescerContractTest` |
| ② 처리량 (JMH) | 장치 자체가 얼마나 빠른가 | **아무것도 안 함** | `./gradlew coalescerThroughput` |
| ③ 200ms 작업 | 실제와 비슷할 때 차이가 있는가 | 200ms 잠자기 | `./gradlew coalescerLatency` |

JMH 는 아주 짧은 Java 코드의 속도를 믿을 만하게 재는 도구다.

한 번에 돌리면 약 35분 걸린다. PC 절전을 꺼 두고, 다른 무거운 작업을 하지 않는다.

```bash
./gradlew coalescerContractTest coalescerThroughput coalescerLatency
```

돌아가는지만 볼 때(약 3분, 숫자는 쓰지 않는다):

```bash
./gradlew -Pquick -Prounds=1 coalescerContractTest coalescerThroughput coalescerLatency
```

결과 파일은 `backend/build/results/coalescer/` 에 `throughput.md` 와 `latency.md` 로 생긴다.

#### ① 계약 테스트 흐름

계약은 구현이 모두 지켜야 하는 약속 네 가지다.

1. 같은 키로 동시에 부르면 작업은 1번만 실행하고 결과를 나눠 가진다.
2. 작업이 예외를 던지면 합류자도 같은 타입의 예외를 받는다.
3. 끝난 키는 성공이든 실패든 지운다. 실패를 기억해 두지 않는다.
4. 서로 다른 키의 작업은 서로 막지 않는다.

같은 시험을 구현마다 한 번씩 돌린다. 여러 스레드를 동시에 보내 작업 횟수, 받은 결과, 예외 타입을 확인한다.

#### ② 처리량 흐름

```
패스 1 ─┐
패스 2  │  패스마다 구현 순서를 바꾸고, 조건마다 JVM 을 새로 띄움
패스 3  ├─▶  예열 1초×5 (버림) ─▶ 측정 1초×5 (기록)
패스 4  │
패스 5 ─┘
            └─▶ 조건별로 5개 값의 중앙값·최소·최대를 계산
```

- 조건은 스레드 1·4·16·64 × 같은 키·다른 키 = 8개다.
- **예열**은 Java 가 실행 중에 코드를 빠르게 바꾸는 시간을 빼기 위한 것이다.
- **순서를 바꾸는 것**은 PC 상태 변화가 한 방식에만 몰리지 않게 하기 위한 것이다.
- 두 방식의 값 범위가 **겹치지 않을 때만** "우위" 또는 "열세"라고 적는다.

한 방식, 한 조건만 돌리려면 이렇게 한다. `impl` 에 `SYNCHRONIZED` 또는 `CONCURRENT_HASH_MAP`, `keys` 에 SAME 또는 DISTINCT, 이름 끝 숫자에 01·04·16·64 를 넣는다. 측정과 같은 조건이 되려면 JDK 17 로 실행한다.

```bash
./gradlew jmhJar
"<JDK17 경로>/bin/java" -jar build/libs/alert-api-0.0.1-SNAPSHOT-jmh.jar \
  'CoalescerThroughputBenchmark.threads16$' -p impl=SYNCHRONIZED -p keys=SAME -f 1
```

계약 테스트와 200ms 실험은 구현을 골라 돌리지 않고 항상 전부 돌린다.

#### ③ 200ms 작업 흐름

```
한 라운드:
  호출 N개를 출발선에 세움 ─▶ 신호와 함께 동시 출발 ─▶ 각자 coalesce(키, 200ms 작업)
  ─▶ 호출마다 끝난 시간 기록, 마지막 호출이 끝난 시간 = 총 소요

조건마다: 예열 1라운드(버림) ─▶ 20라운드 (라운드마다 구현 순서를 돌림)
```

조건은 호출 1·4·16·64개 × 같은 키·다른 키를 두 가지 실행 환경에서 잰다. p95 는 호출 100개 중 95번째로 느린 시간이다.

- **DIRECT:** 호출마다 스레드가 하나씩 있다. 웹 요청에 가깝다.
- **TRANSLATION_POOL:** 운영의 번역 실행기와 같은 설정(기본 5, 최대 10, 대기줄 100). 대기줄이 차기 전에는 스레드 5개가 일한다.

## 6. 결과

측정 환경은 i7-13700H(14코어 20스레드), 메모리 31.6GB, Windows 11, Temurin 17.0.19, JMH 1.37 이다. 전원을 연결하고 "균형 조정" 구성표를 썼다.

### 6-1. ① 계약 테스트

시험은 모두 통과했다. 일반적인 상황의 약속 4개는 두 방식 모두 지킨다. 드문 상황에서 어긋나는 것은 7절에 적었다.

### 6-2. ③ 200ms 작업 (실제에 가까운 조건)

- **DIRECT 8개 조건:** 총 소요 205.2~207.4ms. synchronized 는 ConcurrentHashMap 대비 0.994~1.004배, p95 는 0.995~1.009배다. **차이가 없다.**
- **TRANSLATION_POOL:** 대부분 ConcurrentHashMap 대비 총 소요 ±0.5%, p95 2% 안이다.
- **예외:** TRANSLATION_POOL 의 같은 키 16·64호출은 값이 크게 흔들렸다.

| 호출 수 | 구현 | 총 소요 ms 중앙값 (최소~최대) | 작업 실행 횟수(20라운드) |
|---|---|---|---|
| 16 | synchronized | 413.6 (203.9~829.0) | 40 |
| 16 | ConcurrentHashMap | 207.5 (204.9~616.8) | 28 |
| 64 | synchronized | 415.1 (204.9~1452.0) | 51 |
| 64 | ConcurrentHashMap | 618.5 (205.0~2485.0) | 80 |

스레드가 5개뿐이라 대기줄에 있던 호출이 앞 작업이 **끝나기 전에** 꺼내지면 합류하고, **끝난 뒤에** 꺼내지면 새로 실행한다. 이것은 그때그때의 타이밍에 달렸다. synchronized 가 한 번은 ConcurrentHashMap 의 2배, 한 번은 0.67배라서 **이 조건으로는 우열을 말하지 않는다.**

### 6-3. ② 처리량 (장치만 떼어 잰 값)

단위는 ops/us(100만분의 1초에 처리한 호출 수, 클수록 빠름)이고 5회 중앙값, 괄호는 최소~최대다. 마지막 열은 synchronized 를 ConcurrentHashMap 과 비교한 값이다.

| 스레드 | 키 | synchronized | ConcurrentHashMap | synchronized 대 ConcurrentHashMap |
|---|---|---|---|---|
| 1 | 같은 | 6.86 (6.85~6.99) | 5.86 (5.74~5.89) | 1.17 우위 |
| 1 | 다른 | 6.88 (6.78~7.00) | 5.85 (5.75~5.90) | 1.18 우위 |
| 4 | 같은 | 5.20 (4.69~7.32) | 22.46 (12.18~26.82) | 0.23 열세 |
| 4 | 다른 | 2.51 (2.15~3.83) | 4.46 (3.46~4.58) | 0.56 판단 불가 |
| 16 | 같은 | 5.63 (4.90~6.05) | 66.55 (61.94~94.53) | 0.09 열세 |
| 16 | 다른 | 2.08 (2.02~2.63) | 4.54 (3.64~5.38) | 0.46 열세 |
| 64 | 같은 | 5.28 (4.64~6.57) | 139.76 (126.28~153.91) | 0.04 열세 |
| 64 | 다른 | 1.73 (1.62~4.48) | 10.94 (8.92~11.64) | 0.16 열세 |

읽는 법: "0.46 열세"는 synchronized 가 ConcurrentHashMap 의 46% 속도라는 뜻이다. 1스레드는 겹칠 상대가 없어 같은 키와 다른 키가 사실상 같은 시험이다.

- 혼자일 때(1스레드)는 synchronized 가 17% 빠르다. 호출당 약 25ns 차이다.
- 여럿이면 synchronized 가 급격히 느려진다. 16스레드에서 스레드의 77~78%가 문 앞 대기(`BLOCKED`)였다.

**같은 키 결과는 작업 실행 수와 함께 읽는다.** 위 표는 호출 수이고, 같은 키에서는 대부분이 합류 호출이다.

| 스레드 (같은 키) | 값 (초당 100만 회) | synchronized | ConcurrentHashMap |
|---|---|---|---|
| 4 | 작업 실행 | 1.37 | 0.86 |
| 4 | 합류 | 3.84 | 21.78 |
| 16 | 작업 실행 | 0.38 | 0.38 |
| 16 | 합류 | 5.50 | 67.02 |
| 64 | 작업 실행 | 0.06 | 0.13 |
| 64 | 합류 | 5.35 | 148.14 |

같은 키의 큰 차이(0.04~0.23배)는 주로 **합류 호출을 돌려보내는 수**의 차이다. 실제 작업을 실행한 수의 차이는 그보다 작거나 반대다. 실제 서비스에서 합류자는 수백 ms 에 한 번 합류하므로 이 차이가 나타날 자리가 거의 없다.

### 6-4. 원인 확인

속도 측정과 별도로, 스레드가 어디서 시간을 쓰는지 보는 도구(프로파일러)를 돌렸다.

| 현상 | 본 것 | 확실한 정도 |
|---|---|---|
| synchronized 가 여럿일 때 느림 | `BLOCKED` 4스레드 28~39%, 16스레드 77~78% | 확인 |
| ConcurrentHashMap 이 다른 키에서 스레드를 늘려도 안 빨라짐 | 맵의 내부 장부 갱신과 넣기·빼기에 시간을 씀 | 확인 |
| 1스레드에서 synchronized 가 빠름 | 메모리 사용량은 같고, ConcurrentHashMap 에서만 맵 메서드가 상위에 나타남 | 추정 |

ConcurrentHashMap 의 다른 키 처리량이 16스레드(4.54)보다 64스레드(10.94)에서 높은 이유는 확인하지 못했다.

## 7. ConcurrentHashMap 구현의 드문 결함 2건

비교하는 과정에서 ConcurrentHashMap 구현이 약속을 어기는 드문 상황 두 가지를 테스트로 확인했다. synchronized 구현도 흐름이 같아 같은 문제를 갖는다(두 번째는 코드로만 확인했고 재현하지 않았다). 실제 서비스에서 영향을 준 사례는 확인하지 않았다.

### 7-1. 예외 타입이 바뀜 (약속 2 위반)

`CompletableFuture` 는 보통 예외를 `CompletionException` 이라는 포장지에 싸서 돌려주고, 합류자는 그 포장을 벗긴다. 그런데 작업이 **처음부터 `CompletionException` 을 던지면** 다시 싸지 않으므로, 합류자는 벗기지 말아야 할 것을 벗긴다.

```
작업이 던진 것: CompletionException(원인)
실행자가 받는 것: CompletionException(원인)
합류자가 받는 것: 원인               ← 타입이 달라짐
```

작업이 `Exception`·`Error` 가 아닌 것을 던질 때도 합류자는 포장된 채 받아 타입이 달라진다.

### 7-2. 지난 실패를 다시 받을 수 있음 (약속 3 위반)

이 구현은 실패를 **알리고 나서 지운다.**

```
실행자   실패 ─▶ 상자에 실패 담기 ─────────────▶ 키 지우기
합류자                    └▶ 실패 받음 ─▶ 바로 재시도
                                          └▶ 상자가 아직 남아 있음 ─▶ 지난 실패를 또 받음
```

틈은 아주 짧다. 테스트에서는 실행자를 일부러 멈춰 세워 재현했다.

### 고친다면

예외를 한 겹 더 싸서 담고, 실패일 때만 지우기를 먼저 하면 된다. 이번에는 고치지 않았다. 순서를 바꾸면 `.agents/skills/verify-translation-coalescer-ordering` 의 TLA+ 모델(순서를 수학적으로 검사하는 모델)과 충돌하므로 모델도 함께 고쳐야 한다.

## 8. 결론

**ConcurrentHashMap 을 선택한다.**

- 작업이 200ms 걸리면 어느 방식이든 차이가 보이지 않는다. 장치가 쓰는 시간은 100만분의 1초 단위이고 작업은 0.2초다.
- `synchronized` 는 여럿이 몰릴 때 불리하다. 얻는 것은 혼자일 때의 아주 작은 이득뿐이다.
- ConcurrentHashMap 구현을 다듬은 개선안도 만들어 함께 쟀지만, 속도 이득은 확인되지 않았다.

이 문서는 두 방식 중 무엇을 고를지 비교한 것이다. 한 방식에서 다른 방식으로 바꾼 전후를 잰 것이 아니므로 "성능 개선" 수치로 쓰지 않는다.

## 9. 한계

- PC 한 대, Windows, JDK 17 한 종류다. 성능 코어와 효율 코어가 섞인 노트북이라 4·16스레드의 값 범위가 넓다.
- 64스레드는 논리 코어(20)를 넘어 운영체제의 순서 배정 영향이 섞인다.
- 키는 "전부 같음"과 "전부 다름" 두 극단만 쟀다.
- "범위가 겹치지 않음"은 조심스러운 기준이지만 통계 검정은 아니다.
- 200ms 실험의 작업은 캐시를 다시 확인하지 않는다. 운영 번역 작업은 시작할 때 캐시를 재확인하므로, 새로 실행돼도 곧바로 API 호출이 되지는 않는다.
- 200ms 실험의 첫 실행은 PC 가 절전에 들어가 버리고 다시 쟀다. 처리량 측정은 절전 전에 끝났다.
- 서버가 여러 대인 경우는 다루지 않는다. 두 방식 모두 서버 한 대 안에서만 병합한다.
- TLA+ 모델 검사는 돌리지 않았다.

측정 원자료(JMH JSON, 프로파일 로그)는 저장소 밖 개발일지 폴더 `요청병합_동시성제어_벤치마크_원자료_2026-11-29` 에 있다.
