# CH-MOB

치킨무 놀이터 **몬스터 시스템**. 1단계: 몬스터 머리 위 **이름표 + 체력바** (레이드 제외).

- 서버: Paper 1.21.4 이상 / Java 21
- 선택: MythicMobs (몹 종류로 제외), ModelEngine (모델 키에 맞춰 높이 조절)
- 클라 모드 없이도 모두에게 보여요 (서버가 글자 표시 엔티티를 몹에 태워요).
- **CH-RPGcore 클라 모드(1.11.0 이상) 사용자**는 모드가 직접 그린 `이름 / Lv.23 [네모 체력바]` 로 보여요.
  서버가 이름·MythicMobs 레벨·체력·머리 높이(ModelEngine 포함)를 모드로 보내고, 그 사람에게는 글자 이름표를 숨겨요.

다운로드: [Releases → 최신 빌드](../../releases/tag/latest) 의 `CH-MOB.jar` → 서버 `plugins/`

## 표시
```
      좀비 대장
 |||||||||||||||||||| 1,234/2,000
```
- 이름: MythicMobs 이름(색 포함) 또는 기본 몹 이름
- 체력바: 50% 이상 초록 / 20% 이상 노랑 / 그 아래 빨강 (config 에서 색·칸 수·글자 변경)
- 맞거나 회복하면 바로 갱신, 그 외 1초마다 갱신
- 원래 마인크래프트 이름표는 숨겨요 (이름이 두 번 안 보이게)

## ModelEngine
모델이 붙은 몹이면 **모델 히트박스 높이 × 모델 크기** 를 읽어서 그 위에 띄워요.
ModelEngine 버전이 달라도 안 깨지게 만들었고, 값을 못 읽으면 원래 몹 높이로 표시해요.
몹이 스폰되고 2틱 뒤에 붙이고, 1초마다 높이를 다시 확인해서 모델이 나중에 붙어도 맞춰져요.

## 레이드 제외
- 몹에 태그: `/tag @e[type=...,limit=1,sort=nearest] add 레이드` (`레이드`, `raid`, `boss`, `noplate`)
- MythicMobs 몹 종류: `config.yml` → `exclude.mythic-mobs: [레이드보스_이름]`
- 위더·엔더드래곤은 자동 제외

## 설정 (`config.yml`)
| 항목 | 설명 |
|---|---|
| `nameplate.targets` | `hostile`(적대 몹만) / `all` |
| `nameplate.worlds` | 표시할 월드 (비우면 전부) |
| `nameplate.lines` | 줄 형식 `{name}` `{bar}` `{hp}` `{max}` `{percent}` |
| `nameplate.bar.*` | 칸 수, 글자, 색, 그라데이션 |
| `nameplate.offset` | 머리 위 높이 |
| `nameplate.view-distance` | 보이는 거리 |
| `nameplate.hide-at-full-health` | 풀피면 숨기기 |

## 명령어 (`chmob.admin`)
- `/몹관리 리로드` 설정 다시 불러오기
- `/몹관리 정보` 표시 중인 이름표 수, ModelEngine 연동 여부

## 변경 내역
- **1.1.0** 클라 모드용 몹 정보 전송 (이름·레벨·체력·머리 높이), 모드 사용자에게 글자 이름표 숨김, MythicMobs 레벨
- **1.1.1** 몹 이름 앞의 `[Lv.10]` 을 레벨로 읽음 (모드 화면에선 이름에서 떼고 체력바 왼쪽 Lv 로 표시)
- **1.1.2** CH-Quest NPC 몹에는 이름표·체력바를 붙이지 않음
- **1.0.0** 머리 위 이름표·체력바, 레이드 제외, ModelEngine 모델 높이 자동 적용
