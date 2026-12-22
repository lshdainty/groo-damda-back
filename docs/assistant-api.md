# 담다 챗봇 — 화면 ↔ 백엔드 약속

웹 · 앱의 챗봇 화면(13-④-a 설정 · 13-④-b 대화)이 이 문서만 보고 만들 수 있게 적는다. 코드와 어긋나면 코드가 맞다 — 이 문서를 고친다
(`io.groo.damda.assistant` · 코드 표 `DeskErrorCode` · 문장 `message/messages*.properties`). 백엔드 ↔ 챗봇의 약속은 챗봇 레포
`notes/13-contract.md` 이고, 화면은 그쪽을 몰라도 된다.

## 0. 공통

- 모든 문은 로그인 쿠키(access 토큰 · 세션 있음)로 부른다. 대리 표 · 임베드 · API 토큰은 `AUTH_003`.
- 응답 봉투는 담다 공통(`{"success", "code", "message", "data"}`). 실패하면 `code` 가 아래 표의 낱말이고 `message` 는 서버가 고른 문장
  (요청의 `Accept-Language` — ko · en, 기본 ko). **화면은 `code` 로 문장을 고른다**(화면 문장은 i18n 몫, 서버 문장은 참고).
- 시각 칸은 전부 `[UTC]` 이고 오프셋 없이 나간다(`2026-11-30T01:05:00`) — 웹 `shared/lib/date.ts` · 앱 `core/format/date.dart` 의
  `parseServerUtc` 로 읽는다.
- 금액(달러)은 **글자**다(`"0.30"` · `"1.00"`, 소수 둘째 자리까지). 보낼 때도 글자로 보낸다(숫자도 받는다).
- **답의 언어는 요청의 `Accept-Language` 를 따른다**(화면의 언어 설정 — ko · en, 그 밖은 ko). 웹은 axios 가 이미 싣는다.
  **흘려보내기를 `fetch` 로 읽을 때는 `Accept-Language` 를 직접 붙인다** — 붙이지 않으면 브라우저 언어가 간다. 앱은 Dio 의
  `LangInterceptor` 가 흐름 요청에도 싣는다. 한 대화 안에서 언어를 바꾸면 그다음 답부터 새 언어다(앞 턴은 그때 언어 그대로).
- **화면 종류(묻기 · 흘려 묻기, 2026-12-07)** — 챗봇이 화면마다 다른 길 · 버튼 이름을 맞게 안내하도록 백엔드가 손님 화면 종류를
  가려 챗봇에 `X-Damda-Screen` 으로 넘긴다. 화면이 보낼 것은 웹의 **선택** 머리말 `X-Client-Layout` 하나다.
  - 웹: `X-Client-Layout: desktop`(넓은 화면) · `mobile`(모바일웹). 값은 이 두 낱말 그대로(대소문자 · 공백이 다르면 모름).
    없거나 그 밖의 값이어도 오류가 아니다 — 넓이를 모르는 웹으로 본다. 흘려보내기를 `fetch` 로 읽을 때도 직접 붙인다.
  - 앱: 보낼 것 없다. 요청마다 싣는 `User-Agent: Porest/<버전> (…)`(옛 앱 `Dart/…`)로 가린다 — 이때 `X-Client-Layout` 은 무시한다.
  - 판정(`AgentContract.screenOf`): 앱 UA → `app` / 브라우저 UA + `desktop` → `desktop` · `mobile` → `mobile_web` · 없음 · 그 밖 →
    `web` / UA 가 없거나 둘 다 아님(직접 호출) → **머리말을 보내지 않는다**(챗봇은 화면을 모르는 채 지금처럼 답한다).
    브라우저의 기준은 로그인 기기 이름과 같은 판정(`UserAgentParser.clientKindOf` — Edge · Whale · Samsung Internet · Opera ·
    Firefox · Chrome · Safari 를 알아보는 것). `Mozilla/5.0` 만으로는 브라우저로 보지 않는다.
  - 손님이 보낸 `X-Damda-Screen` 은 옮기지 않는다. User-Agent 원문은 챗봇에 넘기지도 · 로그 · DB 에 남기지도 않는다(낱말만, 저장도 안 함).

## 1. 문 목록

| 문 | 본문 | 응답 `data` | 차례(앞에서 걸리면 그 코드) |
|---|---|---|---|
| `GET /api/v1/users/me/assistant` | — | 상태(아래 2) | 로그인만 — 기능이 꺼져 있어도 된다 |
| `PUT /api/v1/users/me/assistant/settings` | `{enabled?, consent?, dailyCostLimit?, resetDailyCostLimit?}` | 상태 | 켜기 · 상한 · 동의는 `ASSIST_001` → `ASSIST_002`. 끄기만은 언제나 |
| `PUT /api/v1/users/me/assistant/key` | `{"apiKey": "sk-ant-…"}` 한 칸 | 상태 | `ASSIST_001` → `ASSIST_002` → `ASSIST_005` → `ASSIST_006`/`ASSIST_007` |
| `DELETE /api/v1/users/me/assistant/key` | — | 상태 | 언제나 |
| `POST /api/v1/assistant/chat` | `{"question": 글, "conversation"?: 대화 표시}` 두 칸만 | `{answer, outcome, conversation, sources}` | 아래 3 |
| `POST /api/v1/assistant/chat/stream` | 같다 | `text/event-stream`(아래 4) · 시작 전 거절은 JSON 봉투 | 아래 3 |
| `GET /api/v1/assistant/conversations?page=0&size=20` | — | 쪽(아래 5) | 로그인 → `ASSIST_001`. 스위치 · 게이트 · 동의의 판과 무관 |
| `GET /api/v1/assistant/conversations/{id}` | — | 대화 하나(아래 5) | 같다 · 없음/남의 것 `unknown_conversation` 404 |
| `DELETE /api/v1/assistant/conversations/{id}` | — | 없음 · **언제나 같은 성공** | 로그인 → `ASSIST_001` |
| `DELETE /api/v1/assistant/conversations` | — | 없음 · 전부 지우기 | 같다 |

## 2. 상태

```json
{"available": true, "enabled": true, "consentAt": "2026-11-30T01:05:00", "consentRequired": false,
 "dailyCostLimit": "0.30", "dailyCostCustom": false, "dailyCostMax": "1.00",
 "keyRegistered": true, "keyRegisteredAt": "2026-11-30T01:06:00"}
```

- `available` 이 거짓이면 메뉴를 숨긴다(기능 꺼짐 · 이 계정에 안 열림).
- **`consentRequired` 가 참이면 묻기 전에 알림 한 장을 띄운다**(동의가 없거나 낮은 판). 동의하면 `PUT settings {"consent": true}`
  (처음 켤 때는 `{"enabled": true, "consent": true}`). 지금 판은 **2** — "대화가 담다에 90일 보관되고 목록에서 지울 수 있다"를 더한 판이다.
  판 1 에 동의했던 사람은 다음 묻기가 `ASSIST_012` 로 거절된다 — 알림을 다시 보이고 동의를 받는다. 이력 보기 · 지우기는 동의와 무관하다.
- 상한은 `0.01` ~ `dailyCostMax`, 소수 둘째 자리까지(`ASSIST_008`). `resetDailyCostLimit: true` 면 기본값(0.30)으로.

## 3. 묻기 · 이어 묻기

- 처음엔 `conversation` 없이 보낸다. 응답의 `conversation`(**백엔드의 대화 표시 — 무작위 24글자**)을 다음 턴에 그대로 보낸다.
  표시는 추측할 수 없는 불투명 값이고, 챗봇이 만든 id 는 화면에 오지 않는다.
- 차례: `ASSIST_001` 기능 → `ASSIST_002` 게이트 → `ASSIST_003` 스위치 · 동의 → `ASSIST_012` 동의의 판 → `key_missing` · `key_invalid` →
  본문(`not_json` · `too_large` · `bad_json` · `unknown_field` · `bad_question` · `bad_conversation`) → 대화(`unknown_conversation` ·
  `ASSIST_013`) → `ASSIST_011` 동시 자리 → 챗봇의 코드(아래 6).
- **이어 묻기는 시간 제한이 없다(2026-12-22)**: 마지막 턴 뒤 30분이 지났거나 챗봇이 다시 올라와 그 대화를 잊었어도, 백엔드가 저장된
  최근 답 4턴을 챗봇에 다시 건네 같은 대화로 잇는다(아래 7). 화면이 보낼 것 · 받는 모양은 그대로다 — 같은 `conversation` 을 보내면
  같은 `conversation` 이 온다.
- **닫힌 대화(`ASSIST_013` 409)**: 턴이 20개 찼다. 그 대화는 보기 · 지우기만 된다. 화면은 입력 줄 자리에 [이 주제로 새 대화]를 띄우고,
  누르면 `conversation` 없이 보낸다(앞 내용은 이어지지 않는다). 대화 읽기의 `canContinue` 가 거짓(= `closed` 가 참)이면 처음부터 그렇게
  그린다. 드물게 20턴 안인데도 묻는 순간 `ASSIST_013` 이 올 수 있다(다시 건넨 것까지 챗봇이 받지 못했을 때) — 이때 대화는 닫히지
  않으므로 다음 묻기는 다시 이어질 수 있다.
- `unknown_conversation`(404): 그런 표시가 없다(지웠다 · 90일이 지났다 · 남의 것). 새 대화로.
- 답이 온 턴은 전부 저장된다(outcome 과 같이 — `blocked` · `refused` 도). 오류 · 끊김으로 답이 오지 않은 턴은 저장되지 않는다.
  흐름 도중 손님이 끊어도, 답 이벤트까지 백엔드에 왔으면 저장된다(목록을 다시 받으면 보인다).
- **같은 대화는 한 번에 하나만 묻는다** — 그 대화의 답이 아직 오는 중에 같은 `conversation` 으로 또 보내면 챗봇을 부르지 않고
  `conversation_busy`(429)다(백엔드가 막는다 · 다른 대화 · 새 대화는 상관없다). 앞 답이 끝나면(답 · 오류 · 흐름 끝 · 끊김) 다시 물을 수 있다.
- 자동으로 다시 묻지 않는다(같은 질문에 요금이 두 번 든다 — 화면 결정).
- **`sources` — 근거 목록(13-④-b)**: 언제나 배열이다(없으면 `[]`). 답 글의 `[n]` 이 무엇을 가리키는지 답 아래에 "근거 [1] 예산 정하기" 로 그린다.

  ```json
  {"answer": "예산은 설정 > 예산에서 정합니다 [1].", "outcome": "answered", "conversation": "Q2xhdWRlQ29kZTEyMzQ1Njc4",
   "sources": [{"n": 1, "title": "예산 정하기", "from": "담다 사용 안내"}]}
  ```

  - 줄마다 셋뿐: `n`(1 ~ 99 정수 — 답 글의 `[n]`) · `title`(1 ~ 80자) · `from`(출처 이름, 0 ~ 40자 — 빈 글일 수 있다). 최대 10줄 · `n` 오름차순 · 같은 번호 한 번.
  - 실리는 것은 **답 글에 실제로 나온 번호** 가운데 그 턴에 챗봇이 찾은 글의 것만이다. 답 글에 `[n]` 이 있는데 목록에 없을 수 있다(앞 턴의
    번호를 되풀이했다 · 이름에 주소 · 링크 · 태그 모양이 있어 챗봇이 뺐다 · 모양이 틀려 백엔드가 뺐다) — 그때는 그 번호를 그냥 글로 둔다.
  - `outcome` 이 `answered` 가 아니면 `[]`. 이 칸이 없는 옛 챗봇이 답해도 `[]` 로 온다.
  - `title` · `from` 은 수집한 글에서 온 글자다(챗봇의 막는 층을 지났고 백엔드가 길이 · 제어 문자를 다시 본다). **글자로만 그린다** —
    마크다운 · HTML 로 해석하지 않고, 링크로 만들지 않는다.

## 4. 흘려보내기 읽는 법

이벤트는 넷: `progress {"step"}`(닫힌 일곱: check · think · write · docs · my_data · tool · review) → `answer {"answer","outcome","conversation","sources"}`
(한 번, 판정 뒤) → `done {}`. 시작 뒤 실패는 `error {"error","message"}` 하나로 끝. 조용하면 10초마다 주석 줄 `: keep-alive`.

- `answer` 의 `conversation` 은 백엔드의 대화 표시, `sources` 는 근거 목록이다(위 3 과 같은 값 · 같은 규칙). 백엔드는 이 이벤트만
  네 칸으로 다시 지어 넘긴다(그 밖의 이벤트는 받은 바이트 그대로).
- **시작 전 거절은 `Accept` 와 무관하게 JSON 봉투**다 — `Accept: text/event-stream` 하나만 보내도 묻기(`/assistant/chat`)와
  같은 상태 번호 · 같은 `{"success":false,"code","message","data":null}` 로 온다(`Content-Type: application/json`).
  권장 머리말은 `Accept: text/event-stream, application/json`(성공은 이벤트 흐름, 시작 전 거절은 JSON 임을 그대로 적은 것).
- 웹: `fetch(…, {credentials: "include", headers: {"Accept-Language": 화면 언어}, signal})` + `TextDecoderStream`, 빈 줄로 이벤트를 가른다.
  200 이 아니면 JSON 봉투의 `code`. 멈춤 시계 25초. 화면을 떠나면 `abort()`.
- 앱: Dio `ResponseType.stream` + `CancelToken`. 오류 상태의 본문도 흐름으로 온다 — 다 읽어 JSON 으로 푼다.

## 5. 대화 이력

목록(최근 순 · 담다 공통 쪽 모양 `{content, meta}`):

```json
{"content": [{"id": "Q2xhdWRlQ29kZTEyMzQ1Njc4", "title": "지난달 식비 얼마 썼어?", "turnCount": 3,
              "lastTurnAt": "2026-11-30T01:05:00", "closed": false}],
 "meta": {"page": 0, "size": 20, "totalElements": 1, "totalPages": 1, …}}
```

대화 하나:

```json
{"id": "…", "title": "…", "closed": false, "canContinue": true, "lastTurnAt": "2026-11-30T01:05:00",
 "turns": [{"turnNo": 1, "question": "예산은 어디서 정해?", "answer": "… [1]", "outcome": "answered",
            "language": "ko", "answeredAt": "2026-11-30T01:05:00",
            "sources": [{"n": 1, "title": "예산 정하기", "from": "담다 사용 안내"}]}]}
```

- `closed` 는 **20턴이 찼다**는 뜻 하나이고(목록 · 대화 하나 같은 기준), 대화 하나의 `canContinue` 는 언제나 그 반대다. 30분 · 챗봇
  재시작으로는 닫히지 않는다 — 예전에 그렇게 닫힘으로 보였던 대화도 20턴 안이면 다시 `closed: false` · `canContinue: true` 로 온다.
- 제목은 첫 질문의 앞 40글자(줄바꿈은 빈칸 하나, 잘렸으면 끝에 `…`). 이름 바꾸기는 없다.
- 답 글은 판정 뒤의 글 그대로다(정해 둔 거절 문장은 그때의 언어). 화면은 지금 답 블록과 같은 해석기로 그린다.
- 턴마다 `sources`(위 3 과 같은 모양 — 언제나 배열)가 있다. 그 턴의 답과 같이 저장된 목록이고, 근거 목록이 생기기 전의 턴은 `[]` 다.
  목록 문(`GET …/conversations`)에는 싣지 않는다.
- 보관: **마지막 턴 뒤 90일**에 자동으로 지운다(매일 한 번). 사람은 하나 · 전부 지울 수 있다. 지우면 되살릴 수 없다(행째 지운다).
- 스위치를 끄거나 키를 지워도 이력은 남는다. 해지(탈퇴)하면 같이 지워진다.
- 지운 거래 · 일정의 금액 · 이름이 옛 답에 남을 수 있다 — 이력은 "그때의 답"이다.

## 6. 코드 표

| 코드 | 상태 | 뜻 | 화면이 할 일(권고) |
|---|---|---|---|
| `ASSIST_001` | 503 | 기능이 꺼져 있다 | 메뉴 숨김 · 들어왔으면 "쓸 수 없어요" |
| `ASSIST_002` | 403 | 이 계정에 안 열림 | 같다 |
| `ASSIST_003` | 403 | 스위치가 꺼져 있다 · 동의 없음 | 켜기 안내(Result Section) |
| `ASSIST_004` | 400 | 켜려면 동의가 같이 와야 한다 | 알림 한 장 |
| `ASSIST_005` | 400 | 키 모양 | 칸 아래 오류 |
| `ASSIST_006` | 400 | Anthropic 이 키를 거절 | 키 다시 확인 |
| `ASSIST_007` | 503 | 키를 확인하지 못함 | 잠시 뒤 |
| `ASSIST_008` | 400 | 상한 범위 밖 | 칸 아래 오류 |
| `ASSIST_009` | 502 | 챗봇과 연결 못 함(속은 접었다) | 잠시 뒤 |
| `ASSIST_010` | 504 | 챗봇이 제때 답하지 못함 | 잠시 뒤 |
| `ASSIST_011` | 429 | 열린 대화가 많다(사람당 · 전체) | 잠시 뒤 |
| **`ASSIST_012`** | 403 | **동의가 낮은 판** — 이력 저장 전의 알림 | 알림 한 장 → `PUT settings {"consent": true}` |
| **`ASSIST_013`** | 409 | **닫힌 대화** — 20턴(드물게 다시 건넨 것까지 챗봇이 못 받음) | [이 주제로 새 대화] |
| `bad_json` · `unknown_field` · `bad_question` · `bad_conversation` · `not_json` · `too_large` | 400 · 415 · 413 | 본문 모양 | 일반 오류(화면 버그) |
| `key_missing` | 400 | 키 없음 | 설정의 키 넣기로 |
| `key_invalid` | 403 | 모델 서버가 키를 거절 — 키가 "확인 안 됨"이 된다 | 상태를 다시 받고 키 넣기로 |
| `key_limited` | 429 | Anthropic 쪽 한도 · 잔액 | 안내 |
| `model_busy` · `server_error` · `timeout` | 503 · 500 · 504 | 잠시 뒤 | Callout + [다시 묻기](요금 안내) |
| `daily_cost` · `daily_calls` | 429 | 하루 상한(UTC 자정 = 한국 오전 9시에 풀림) | 상한 바꾸기로 |
| `too_many` · `busy` · `conversation_busy` | 429 | 분당 · 서버 동시 · 같은 대화 겹침 | 잠시 뒤 |
| `unknown_conversation` | 404 | 그런 대화 표시가 없다 | 새 대화 |

`conversation_full`(409)은 이제 화면에 오지 않는다 — 저장된 대화면 백엔드가 다시 건네 잇고, 그래도 안 되면 `ASSIST_013` 으로 바뀐다.

## 7. 백엔드 ↔ 챗봇 — 이어 묻기를 다시 건네는 길 (참고 · 화면은 몰라도 된다)

약속의 원문은 챗봇 레포 `notes/13-contract.md` 이고 코드는 `AgentContract` · `AssistantRelayService`(2026-12-22 사용자 결정).

- **언제**: 이어 묻는 요청에서 그 대화에 챗봇 id 가 없거나 마지막 턴 뒤 30분(`AssistantHistoryService.AGENT_IDLE`)이 지났으면
  처음부터 다시 건네는 길로 보낸다. 아니면 지금 길(`{"question", "conversation": 챗봇 id}`). 지금 길에서 챗봇이 `unknown_conversation`
  (재배포 직후) · `conversation_full`(챗봇 안쪽 셈이 먼저 찼다)을 주면 대화를 닫지 않고 그 자리에서 **한 번만** 다시 건네는 길로 보낸다.
  다시 건넨 것도 그 둘이면 `ASSIST_013`. 흘려보내기는 시작 전 거절일 때만 다시 보낸다(손님에게 한 바이트도 나가기 전).
- **본문**: `{"question": 글, "history": [{"question": 글, "answer": 글}, …]}` — `conversation` 칸 없음. `history` 는 그 대화의
  outcome 이 `answered` 인 턴의 최근 4개(쿼리 한 번), 오래된 것부터. 질문은 DB 의 원문, 답은 저장된 글 그대로(백엔드는 거르지 않는다 —
  챗봇이 쌍마다 다시 거른다). 직렬화한 본문이 **48KB** 를 넘으면 오래된 쌍부터 뺀다(이 길에서만 — 평소 길은 8KB). 쌍이 0개면
  `history` 칸 없이 `{"question"}` 만(빈 목록은 보내지 않는다).
- **응답**: 지금과 같다. `conversation` 이 새 챗봇 id 이고, 백엔드는 같은 DB 대화의 `agent_conversation_id` 를 그것으로 바꾼다.
  대화 표시 · `turn_no` · `turn_count` 는 이어진다.
- 챗봇의 `bad_history`(400)는 백엔드가 모양을 잘못 보냈다는 뜻이라 `unknown_field` 처럼 `ASSIST_009` 로 접는다.
- `user_assistant_conversation.is_closed` 칸은 이제 읽지도 쓰지도 않는다(칸 걷기는 groo-sql 마이그레이션과 함께 뒤의 따로 PR).
