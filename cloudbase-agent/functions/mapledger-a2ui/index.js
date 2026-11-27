/**
 * CloudBase HTTP Cloud Function: mapledger-a2ui
 * Unified fast A2UI v0.9 generator combining trajectory + report without verbose AI prose.
 * Asks Volcengine Ark only for a concise <=8-char persona tag (`max_tokens: 80`),
 * then deterministically compiles exact metrics, CategoryBar, and chronological PlaceCards.
 */

const CATALOG_ID = 'mapledger.spatial.v1';

const CORS_HEADERS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type, Authorization',
};

function ndjsonResp(statusCode, lines) {
  return {
    isBase64Encoded: false,
    statusCode,
    headers: {
      ...CORS_HEADERS,
      'Content-Type': 'application/x-ndjson; charset=utf-8',
      'Cache-Control': 'no-store',
    },
    body: lines.map((obj) => JSON.stringify(obj)).join('\n') + '\n',
  };
}

function jsonResp(statusCode, obj) {
  return {
    isBase64Encoded: false,
    statusCode,
    headers: {
      ...CORS_HEADERS,
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    },
    body: JSON.stringify(obj),
  };
}

function formatYuan(val) {
  const num = Number(val || 0);
  return Number.isInteger(num) ? String(num) : num.toFixed(2).replace(/\.?0+$/, '');
}

function formatDay(ms) {
  const d = new Date(Number(ms || Date.now()) + 8 * 3600 * 1000);
  const m = d.getUTCMonth() + 1;
  const day = d.getUTCDate();
  const hh = String(d.getUTCHours()).padStart(2, '0');
  const mm = String(d.getUTCMinutes()).padStart(2, '0');
  return `${m}月${day}日 ${hh}:${mm}`;
}

function buildWelcomeStream(surfaceId = 'story_welcome') {
  return [
    { version: 'v0.9', createSurface: { surfaceId, catalogId: CATALOG_ID } },
    {
      version: 'v0.9',
      updateComponents: {
        surfaceId,
        components: [
          { id: 'root', component: 'Column', children: ['w_card'] },
          { id: 'w_card', component: 'Card', children: ['w_title', 'w_actions'] },
          { id: 'w_title', component: 'Text', text: '暂无消费记录，可先预览示例轨迹', variant: 'h3' },
          { id: 'w_actions', component: 'ActionRow', children: ['btn_sample', 'btn_close'] },
          { id: 'btn_sample', component: 'Button', label: '体验上海示例漫游', primary: true, action: { name: 'demo.seed_preview' } },
          { id: 'btn_close', component: 'Button', label: '去记一笔', primary: false, action: { name: 'map.close_story' } },
        ],
      },
    },
  ];
}

async function fetchShortTag(expenses, summaries) {
  const apiKey = process.env.ARK_API_KEY;
  if (!apiKey) return null;

  const baseUrl = (process.env.ARK_BASE_URL || 'https://ark.cn-beijing.volces.com/api/plan/v3').replace(/\/$/, '');
  const model = process.env.ARK_MODEL || 'deepseek-v4-1-flash';

  const summaryHint = summaries.slice(0, 8).map((s) => `${s.placeName}(${s.category},${s.visits}次)`).join('、');
  const recentHint = expenses.slice(-8).map((e) => `${e.placeName}¥${formatYuan(e.amountYuan)}`).join('、');

  const res = await fetch(`${baseUrl}/chat/completions`, {
    method: 'POST',
    signal: AbortSignal.timeout(8000),
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${apiKey}`,
    },
    body: JSON.stringify({
      model,
      temperature: 0.4,
      max_tokens: 60,
      response_format: { type: 'json_object' },
      messages: [
        { role: 'system', content: '返回纯JSON，仅一个字段 {"tag":"4到8个中文字的城市消费画像标签"}，禁止多余解释。' },
        { role: 'user', content: `地点:${summaryHint || recentHint}` },
      ],
    }),
  });

  if (!res.ok) throw new Error(`Ark HTTP ${res.status}`);
  const data = await res.json();
  const content = (data?.choices?.[0]?.message?.content || '').replace(/^```json\s*/i, '').replace(/```$/i, '').trim();
  const parsed = JSON.parse(content);
  const tag = String(parsed?.tag || '').trim().slice(0, 10);
  return tag || null;
}

function compileUnifiedStream(surfaceId, expenses, summaries, shortTag) {
  const ordered = expenses.slice().sort((a, b) => Number(a.createdAt || 0) - Number(b.createdAt || 0)).slice(-20);
  const summaryMap = new Map(summaries.map((s) => [s.placeId, s]));
  const totalYuan = ordered.reduce((acc, e) => acc + Number(e.amountYuan || 0), 0);
  const avgYuan = totalYuan / Math.max(ordered.length, 1);
  const uniquePlaces = new Set(ordered.map((e) => e.placeId)).size;

  const byCatMap = new Map();
  for (const e of ordered) {
    const cat = e.category || '其他';
    byCatMap.set(cat, (byCatMap.get(cat) || 0) + Number(e.amountYuan || 0));
  }
  const catEntries = Array.from(byCatMap.entries()).sort((a, b) => b[1] - a[1]);
  const topCat = catEntries[0]?.[0] || '消费';
  const tag = shortTag || (uniquePlaces >= 5 ? '城市探索家' : `${topCat}常客`);

  const catItems = catEntries.map(([label, val]) => ({
    category: label,
    label,
    percent: Math.max(1, Math.round((val * 100) / Math.max(totalYuan, 0.01))),
    amount: `¥${formatYuan(val)}`,
  }));

  const stops = ordered
    .map((e) => {
      const visits = summaryMap.get(e.placeId)?.visits || 1;
      return {
        placeId: e.placeId,
        placeName: e.placeName,
        category: e.category || '其他',
        lat: Number(e.lat),
        lng: Number(e.lng),
        subtitle: `${formatDay(e.createdAt)} · ¥${formatYuan(e.amountYuan)}`,
        badge: visits > 1 ? `来过${visits}次` : (e.category || '其他'),
        note: e.note || '',
      };
    })
    .filter((s) => Number.isFinite(s.lat) && Number.isFinite(s.lng));

  const shareText = [
    `📍 MapLedger 消费足迹 · ${tag}`,
    `累计 ¥${formatYuan(totalYuan)} · ${ordered.length} 笔 · ${uniquePlaces} 处`,
    ...stops.map((s, i) => `${i + 1}. ${s.placeName} (${s.subtitle})`),
  ].join('\n');

  const rootChildren = ['u_tag', 'u_metrics', 'u_catbar', 'u_hdr'];
  const components = [
    { id: 'root', component: 'Column', children: rootChildren },
    { id: 'u_tag', component: 'Chip', label: tag, tone: 'accent' },
    {
      id: 'u_metrics',
      component: 'MetricRow',
      items: [
        { label: '累计消费', value: `¥${formatYuan(totalYuan)}` },
        { label: '笔数 / 地点', value: `${ordered.length}笔·${uniquePlaces}处` },
        { label: '单笔均值', value: `¥${formatYuan(avgYuan)}` },
      ],
    },
    { id: 'u_catbar', component: 'CategoryBar', items: catItems },
    { id: 'u_hdr', component: 'Text', text: '消费时间轴', variant: 'caption' },
  ];

  stops.forEach((s, idx) => {
    const cid = `stop_${idx}`;
    rootChildren.push(cid);
    components.push({
      id: cid,
      component: 'PlaceCard',
      placeId: s.placeId,
      title: `${idx + 1}. ${s.placeName}`,
      subtitle: s.subtitle,
      category: s.category,
      note: s.note,
      badge: s.badge,
      lat: s.lat,
      lng: s.lng,
      action: { name: 'replay.jumpTo', context: { index: idx } },
    });
  });

  rootChildren.push('u_actions');
  components.push(
    { id: 'u_actions', component: 'ActionRow', children: ['u_share'] },
    { id: 'u_share', component: 'Button', label: '分享报告', primary: true, action: { name: 'share.text', context: { text: shareText } } },
  );

  const routePoints = stops.map((s) => ({ lat: s.lat, lng: s.lng }));
  const highlightedPlaceIds = Array.from(new Set(stops.map((s) => s.placeId)));

  return [
    { version: 'v0.9', createSurface: { surfaceId, catalogId: CATALOG_ID } },
    { version: 'v0.9', updateDataModel: { surfaceId, path: '/', value: { routePoints, highlightedPlaceIds } } },
    { version: 'v0.9', updateComponents: { surfaceId, components } },
  ];
}

exports.main = async (event) => {
  const method = (event.httpMethod || event.requestContext?.http?.method || 'POST').toUpperCase();
  if (method === 'OPTIONS') {
    return { isBase64Encoded: false, statusCode: 204, headers: CORS_HEADERS, body: '' };
  }
  if (method === 'GET') {
    return jsonResp(200, {
      ok: true,
      service: 'mapledger-a2ui',
      protocol: 'a2ui/v0.9',
      catalogId: CATALOG_ID,
      llmConfigured: Boolean(process.env.ARK_API_KEY),
    });
  }

  const requiredToken = (process.env.AGENT_AUTH_TOKEN || '').trim();
  if (requiredToken) {
    const headers = event.headers || {};
    const auth = headers.authorization || headers.Authorization || '';
    if (auth !== `Bearer ${requiredToken}`) {
      return jsonResp(401, { ok: false, error: 'Unauthorized' });
    }
  }

  let body = {};
  try {
    body = typeof event.body === 'string' ? JSON.parse(event.body || '{}') : event.body || {};
  } catch {
    return jsonResp(400, { ok: false, error: 'Invalid JSON body' });
  }

  const surfaceId = body.surfaceId || 'story_unified';
  const ctx = body.context || {};
  const expenses = Array.isArray(ctx.recentExpenses) ? ctx.recentExpenses : [];
  const summaries = Array.isArray(ctx.placeSummaries) ? ctx.placeSummaries : [];

  if (expenses.length === 0 && summaries.length === 0) {
    return ndjsonResp(200, buildWelcomeStream(surfaceId));
  }

  let tag = null;
  try {
    tag = await fetchShortTag(expenses, summaries);
  } catch (err) {
    console.warn('Ark short tag fallback:', err?.message || err);
  }

  return ndjsonResp(200, compileUnifiedStream(surfaceId, expenses, summaries, tag));
};
