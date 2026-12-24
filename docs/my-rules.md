# 내 규칙과 MCP 도구

AI에게 "배달은 식비에서 빼서 따로 봐줘"라고 말하면 규칙으로 저장하고, 서버가 그 규칙으로 합계를 계산합니다.
**원래 거래와 기본 분류는 바뀌지 않습니다.** 조회할 때만 규칙을 덧씌우므로 규칙을 지우면 원래대로 돌아옵니다.

## 규칙

| 항목 | 뜻 |
| --- | --- |
| 조건 | 제목에 든 말(`titleKeyword`), 수입·지출(`type`), 기본 분류(`category`), 금액 범위(`minAmount`, `maxAmount`). 적은 조건이 모두 맞아야 함. `type`만으로는 만들 수 없음 |
| `LABEL` | 맞는 거래를 내가 정한 이름(`label`)으로 묶음 |
| `EXCLUDE` | 맞는 거래를 합계에서 뺌 |

- 제목은 띄어쓰기, 대소문자, 전각·반각을 구분하지 않습니다.
- 여러 규칙에 맞으면 **가장 나중에 만든 규칙 하나만** 적용합니다.
- 월 시작일은 1~28일입니다. 25일로 정하면 `2026-12`는 2026-12-25부터 2027-01-24까지입니다. "이번 달"은 한국 날짜로 정합니다.
- 앱 화면, 예산, 기존 리포트 API에는 아직 적용하지 않습니다.

## 도구

| 도구 | 하는 일 | 필요한 권한 |
| --- | --- | --- |
| `search_transactions` | 기간·제목·금액·분류·내 이름으로 거래 찾기 | `TRANSACTIONS_READ` |
| `preview_rule` | 저장하지 않고 바뀔 거래 보기 | `TRANSACTIONS_READ` |
| `get_my_report` | 내 규칙과 월 시작일로 계산한 수입·지출 | `REPORTS_READ` |
| `list_rules` | 규칙 목록과 월 시작일 | `REPORTS_READ` |
| `save_rule`, `delete_rule`, `set_month_start_day` | 규칙 저장·삭제, 월 시작일 변경 | `RULES_WRITE` |

기존 도구 4개(`get_recent_transactions`, `get_monthly_expense_summary`, `get_category_expenses`, `get_monthly_income_expense_summary`)는 규칙을 적용하지 않은 원래 값을 돌려줍니다.

## 연결

내 기기용 주소의 `/connect` 화면([가져오기 화면](statement-import.md)과 같은 곳, Tailscale 필요)에서 토큰을 만들어 AI 서비스에 넣습니다.

- 주소는 `https://<서버>/mcp`, 인증은 요청 헤더 `Authorization: Bearer <토큰>`입니다.
- 토큰은 만들 때 한 번만 보이고 서버에는 해시만 남습니다. 새로 만들거나 연결을 끊으면 앞 토큰은 바로 못 씁니다.
- "AI가 내 규칙을 바꿀 수 있게 하기"를 끄면 읽기만 됩니다. 토큰은 그대로 둡니다.
- 연결한 AI 서비스에는 거래의 날짜, 제목, 금액, 분류가 전달됩니다. 알림 원문과 올린 파일은 보내지 않습니다.

화면 없이 설정값으로 연결할 수도 있습니다: `MCP_INITIAL_TOKEN`(32자 이상), `MCP_LINKED_USER_ID`, `MCP_ENABLED=true`, 규칙을 바꾸게 하려면 `MCP_ALLOW_RULE_WRITES=true`.
