# Generated art inventory

The built-in ImageGen tool produced three transparent master sheets. `export.py` crops aligned cells and encodes WebP for the Android app. The Android system font supplies English, Korean and numbers. Compose supplies the button's accessible text, hit area and state. The images in these labeled controls are decorative. At the first 360 dp checkpoint, the home title, hero and two native actions fit at default text size. The remaining sheets were generated after that check.

| Master | Cells in row-major order | Consumer |
|---|---|---|
| first-six.png | hero, hold pawn, rule pawn, discretionary AI pawn, create, recorded match | Home, portfolio identity, private result card |
| match-actions.png | connect, practice, interpret, edit, clarify, compare, sign, turning point, change, rematch, challenge, evidence, verify, share, copy, download | Wallet, strategy editor, review, replay, league and settings |
| controls.png | retry, stake, buy, sell, hold, home, league, my ghosts, back, close, settings, more, alerts, import, memo, open match | Navigation, actions, inbox, staking and model setup |

`android/app/src/main/res/drawable-nodpi/` contains the 38 generated raster exports. The hero is sized for the large display and includes its own transparent margins. Controls scale within a native button. Focus, disabled, selection, loading and pressed appearance are controlled by Android. The source canvases remain in this directory for larger exports.

## Action names

| Resource | English / 한국어 | Target or state |
|---|---|---|
| act_create, act_replay | Create a ghost / 고스트 만들기 · Explore a recorded match / 기록된 경기 보기 | Home → basket or recording |
| act_connect, act_practice | Connect wallet / 지갑 연결 · Use practice assets / 연습 자산 쓰기 | External wallet or local practice |
| act_interpret, act_edit, act_clarify | Interpret / 전략 읽기 · Edit / 규칙 편집 · Clarify / 기준 선택 | Local inference, form, clarification |
| act_compare, act_sign | Compare ghosts / 전략 비교 · Sign and start / 서명하고 시작 | Compare thresholds, review signature |
| act_turning, act_change, act_rematch | Open turning point / 승부처 보기 · Change one rule / 조건 하나 바꾸기 · Rematch / 다시 겨루기 | Select event, edit new version, start new match |
| act_challenge, act_evidence, act_verify | Challenge / 내 지갑에서 도전 · Evidence / 근거 보기 · Verify / 서명 확인 | Strategy fork, source data, verification |
| act_share, act_copy | Share result / 결과 공유 · Copy link / 링크 복사 | Android Sharesheet, public link |
| act_download, act_import, act_retry | Download model / 모델 받기 · Import model file / 모델 가져오기 · Retry / 재시도 | Settings, installation and retry |
| act_stake, act_buy, act_sell, act_hold | Stake / 스테이킹 · Buy / 매수 · Sell / 매도 · Hold / 관망 | Strategy actions |
| nav_home, nav_league, nav_ghosts | Home / 홈 · League / 리그 · My ghosts / 내 고스트 | Primary navigation |
| util_back, util_close, util_settings, util_more | Back / 뒤로 · Close / 닫기 · Settings / 설정 · More / 더보기 | Navigation utilities |
| act_sign, act_buy, act_hold, act_rematch | Start a wallet match / 지갑으로 첫 경기 시작 · Sign and start match / 서명하고 경기 시작 · Race again / 다시 겨루기 | Phone-only, private signature review and live result |
| ghost_rule | Ghost Wallet · My match / Ghost Wallet · 내 경기 | Optional Android home-screen widget opens the latest private match |
| act_alerts, act_memo, act_open | Match updates / 경기 알림 · Devnet proof / Devnet 증명 · Open match / 경기 열기 | Notifications, optional Memo, archive |

Each output exists independently. For the exact labels attached to individual buttons in this build, see `MainActivity.kt`, `Design.kt`, `Replay.kt` and the feature composables. Some operations use system dialogs or native text-only controls.

## Provenance

The six-cell master was generated from a text description. The other two masters used that first sheet as their style reference. The delivered sources contain the original PNG outputs and the Android derivatives. No third-party character, stock illustration or proprietary typeface file was supplied as an art input. OpenAI's published terms address ownership of generated output between the customer and OpenAI, subject to applicable law and the agreement governing the account. [Terms of use](https://openai.com/policies/terms-of-use/) · [Services agreement](https://openai.com/policies/services-agreement/)

## Generation prompts

### Master 1

Production asset atlas for Ghost Wallet, a premium Korean-designed native finance experiment. One clean THREE-column TWO-row sprite master, six equally sized cells, each object's full silhouette and contact shadow entirely INSIDE the middle 80% of its own cell. Transparent background, no gridlines, no typography, no numerals, no letters, no logos. Top left: hero scene of two small warm translucent ivory porcelain ghost pawns with tiny deep navy dot eyes leaving one common starting line on gently diverging pale cobalt rails. Top middle: single low round ivory hold ghost, smooth squat pebble dome, 3 soft hem scallops. Top right: single taller ivory rules ghost with thin cobalt waist band and squared hem. Bottom left: single similar discretionary ghost with lilac corner and a distinctive asymmetric notch. Bottom middle: button ornament, a little ivory ghost stepping across a small cobalt sill. Bottom right: button ornament, two overlapping cobalt/ivory porcelain frames with a small embossed play triangle. Orthographic three-quarter design, studio soft upper left light, calming matte finish. Distinct generous spacing, precise aligned 3x2 grids. Render landscape 1536x1024, two rows of three equally sized cells, objects in same perspective. All charts and titles are drawn separately by native controls.

### Master 2

Production Android icon sprite atlas, style reference ONLY the attached ghost master. Warm matte ivory porcelain with crisp cobalt glaze accents, soft key light from upper left, clean orthographic 3/4 views. Every object is centered in EXACTLY one uniformly aligned square cell with generous gutter, isolated true transparent background. NO text, numerals, borders, lines between cells, added UI, money symbols, QR codes, watermarks, or lettering. Compose users will view at 28dp, so bold low-detail geometry. Square sheet FOUR columns and FOUR rows, exactly 16 equally sized icons. Left-to-right by row: 1 two interlocking blue ceramic clamps (connect), 2 shallow tray holding two unmarked tokens (practice), 3 porcelain pencil with branching trace (interpret), 4 simple notched pencil (edit). Row 2: 5 bifurcated path marker (clarify), 6 two side-by-side profile ghost pawns (compare), 7 cobalt hand stamp with base (sign), 8 forked 3-dimensional wayfinding marker (turning point). Row 3: 9 split rails with one shifted track (change rule), 10 two opposing pawns at a starting line (rematch), 11 small invitation envelope between violet and ivory pawns (challenge), 12 magnifying lens (evidence). Row 4: 13 engraved seal medallion (verify), 14 a folded score card with raised corner (share), 15 two interlocking chain links (copy), 16 one microchip slotting into shallow box (download).

### Master 3

Production Android icon sprite atlas, style reference ONLY the attached ghost master. Warm matte ivory porcelain with crisp cobalt glaze accents, soft key light from upper left, clean orthographic 3/4 views. Every object is centered in EXACTLY one uniformly aligned square cell with generous gutter, isolated true transparent background. NO text, numerals, borders, lines between cells, added UI, money symbols, QR codes, watermarks, or lettering. Compose users will view at 28dp, so bold low-detail geometry. Square sheet FOUR columns and FOUR rows, exactly 16 equally sized icons. Left-to-right by row: row 1 single curved circular arrow (retry), tiny closed lock on a plinth (stake), one tile descending into a tray (buy), one tile leaving tray upwards (sell). Row 2: low resting pebble with quiet flat bottom (hold), a simple house (home), a 3 level asymmetric podium (league), two overlapping ghost silhouettes (my ghosts). Row 3: a left facing curved arrow (back), an x shape (close), a single simple cog (settings), 3 aligned beads (more). Row 4: small ringing bell (alerts), upturned open box with small chip being lifted (import), a small paper slip touching a blockchain ledger with a blue impressed seal (memo), a small square archive drawer with a round handle (open match).

