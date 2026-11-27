# MapLedger A2UI v0.9 Spatial Protocol (`mapledger.spatial.v1`)

MapLedger acts as a pure **A2UI v0.9** client renderer over **HTTP / SSE (or NDJSON)**. Your external Python/TypeScript Agent service calls any LLM and streams declarative UI messages that MapLedger renders with native Jetpack Compose glassmorphic widgets.

## 1. Request Payload (Client → Agent)

`POST <AgentEndpointUrl>`
- Headers:
  - `Content-Type: application/json; charset=utf-8`
  - `Accept: text/event-stream, application/x-ndjson, application/json`
  - `Authorization: Bearer <token>` (optional, configured in Settings)

```json
{
  "protocol": "a2ui/v0.9",
  "catalogId": "mapledger.spatial.v1",
  "prompt": "帮我生成本周的时空漫游手账",
  "surfaceId": "story_main",
  "userAction": {
    "name": "replay.jumpTo",
    "context": { "index": 2 }
  },
  "context": {
    "center": { "lat": 31.2304, "lng": 121.4737 },
    "placeSummaries": [
      {
        "placeId": "amap:B0FF...",
        "placeName": "武康路角落咖啡",
        "category": "餐饮",
        "visits": 4,
        "totalYuan": 152.0,
        "lastAt": 1764200000000,
        "lat": 31.2116,
        "lng": 121.4377
      }
    ],
    "recentExpenses": [
      {
        "id": 12,
        "placeId": "amap:B0FF...",
        "placeName": "武康路角落咖啡",
        "placeType": "咖啡厅",
        "category": "餐饮",
        "amountYuan": 38.0,
        "createdAt": 1764200000000,
        "lat": 31.2116,
        "lng": 121.4377,
        "note": "梧桐树影下的冰拿铁"
      }
    ]
  }
}
```

## 2. Response Stream (Agent → Client)

Stream **JSON Lines** or **SSE `data: {...}`** events (or return a single JSON object / JSON array).

```json
{"version":"v0.9","createSurface":{"surfaceId":"story_main","catalogId":"mapledger.spatial.v1"}}
{"version":"v0.9","updateComponents":{"surfaceId":"story_main","components":[
  {"id":"root","component":"Column","children":["card_1","stop_1"]},
  {"id":"card_1","component":"Card","children":["chip_1","title_1","metrics_1"]},
  {"id":"chip_1","component":"Chip","label":"本周漫游","tone":"accent"},
  {"id":"title_1","component":"Text","text":"你的城市散步轨迹","variant":"h2"},
  {"id":"metrics_1","component":"MetricRow","items":[
    {"label":"站点","value":"4 站"},
    {"label":"总计","value":"¥276"}
  ]},
  {"id":"stop_1","component":"PlaceCard","placeId":"amap:B0FF...","title":"1. 武康路角落咖啡","subtitle":"11月27日 · ¥38","category":"餐饮","note":"梧桐树影下的冰拿铁","badge":"来过4次","lat":31.2116,"lng":121.4377,"action":{"name":"map.flyTo","context":{"lat":31.2116,"lng":121.4377,"zoom":17.0,"placeId":"amap:B0FF..."}}}
]}}
```

Supports `${/path}` template binding via `updateDataModel` (e.g. `{"updateDataModel":{"surfaceId":"story_main","path":"/","value":{"city":"上海"}}}`), as well as v0.8 aliases (`surfaceUpdate`, `dataModelUpdate`).

## 3. Registered Component Catalog (`mapledger.spatial.v1`)

| Component | Key Props | Notes |
| :--- | :--- | :--- |
| `Column` / `Row` / `ActionRow` | `children: string[]` | Layout containers (`ActionRow` scrolls horizontally) |
| `Card` | `children: string[]` | Glassmorphic frosted card |
| `ReportHero` | `badge`, `title`, `period`, `narrative` | Glass visual report cover header |
| `CategoryBar` | `items: [{category, label, percent, amount}]` | Animated multi-segment category distribution bar |
| `InsightCard` | `title`, `body`, `tone` (`accent`, `neutral`) | Glass AI insight callout card |
| `Text` | `text`, `variant` (`h1`, `h2`, `h3`, `body`, `caption`, `quote`) | Supports `${/dataPath}` binding |
| `Chip` / `Badge` | `label`, `tone` (`accent`, `neutral`) | Pill tag |
| `Divider` | — | Hairline separator |
| `Button` | `label`, `primary: boolean`, `action` | Glass or accent pill button |
| `MetricRow` | `items: [{label, value}]` | Up to 3 compact KPI tiles |
| `PlaceCard` | `placeId`, `title`, `subtitle`, `category`, `note`, `badge`, `lat`, `lng`, `action` | Interactive glass POI card |
| `ReplayControls` | `title` | Bound to client `ReplayState` (play/pause/step) |

## 4. Client-Handled Actions

Actions dispatched by `Button` / `PlaceCard` / `ReplayControls`:
- `map.flyTo`: `{ lat, lng, zoom?, placeId? }` — flies map camera and highlights pin
- `map.drawRoute`: `{ points: [{lat, lng}], placeIds?: string[], fit?: boolean }` — renders glowing polyline on Amap
- `map.fitRoute` / `map.clearRoute` — fits camera to active route or clears overlay
- `map.highlightPlaces`: `{ placeIds: string[], fit?: boolean }` — highlights selected pins and dims others
- `map.close_story`: closes the Story overlay
- `replay.play` / `replay.pause` / `replay.step` (`delta`) / `replay.jumpTo` (`index`)
- `ledger.openPlace`: `{ placeId }` — opens `PlaceDetailScreen`
- `share.text`: `{ text }` — opens Android Sharesheet
- Any unrecognized `action.name` is forwarded back to your Agent server as `userAction` when in `REMOTE_AGENT` mode.

## 5. CloudBase Reference Deployment (`cloudbase-agent/`)

A zero-dependency Node.js 20 CloudBase SCF implementation is included in [cloudbase-agent/](file:///home/ubuntu/mapledger/cloudbase-agent/functions/mapledger-a2ui/index.js) and deployed to:
`https://liquid-beetle-d7g8y2gwfa2ed3e94-1251781880.ap-shanghai.app.tcloudbase.com/mapledger-a2ui`

Server-side environment variables (stored in CloudBase runtime, never in git):
- `ARK_API_KEY`
- `ARK_BASE_URL` (default `https://ark.cn-beijing.volces.com/api/plan/v3`)
- `ARK_MODEL` (default `deepseek-v4-1-flash`)
- `AGENT_AUTH_TOKEN` (optional Bearer token)

