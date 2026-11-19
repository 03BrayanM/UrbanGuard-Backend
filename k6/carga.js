// Pruebas de carga y estrés de UrbanGuard con k6
//
// Requisitos (stack en modo CI, el mismo que usa ZAP):
//   bash infra/ci/prepare.sh   -> genera los JWT de prueba
//   bash infra/ci/seed.sh      -> carga los datos de prueba
//
// Ejecución desde la raíz del repo (guardar este archivo en k6/carga.js):
//   Carga:   k6 run -e SCENARIO=load   k6/carga.js
//   Estrés:  k6 run -e SCENARIO=stress k6/carga.js
//
// Reporte HTML con gráficas (k6 0.49 o superior):
//   K6_WEB_DASHBOARD=true K6_WEB_DASHBOARD_EXPORT=reporte-carga.html k6 run -e SCENARIO=load k6/carga.js

import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';
import { textSummary } from 'https://jslib.k6.io/k6-summary/0.0.2/index.js';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
// La ruta es relativa a este archivo (k6/carga.js)
const TOKENS_DIR = __ENV.TOKENS_DIR || '../infra/ci/.generated/tokens';
const COMPLEX_ID = __ENV.COMPLEX_ID || '11111111-1111-4111-8111-111111111111';
const SCENARIO = __ENV.SCENARIO || 'load';
const SLEEP_SECONDS = 1.5;
const P95_LIMIT_MS = 200;

// Se usan admin y residente: ambos pueden crear invitaciones de visitantes.
const TOKENS = [
  open(`${TOKENS_DIR}/admin.jwt`).trim(),
  open(`${TOKENS_DIR}/resident.jwt`).trim(),
];

const respuestas429 = new Counter('respuestas_429');
const erroresReales = new Rate('errores_reales');

const ENDPOINTS = [
  'users_me',
  'complexes',
  'unread_count',
  'visitor_invitation',
  'device_token',
];

// Carga: nivel normal, dentro del límite del gateway (10 req/s por usuario).
const LOAD_STAGES = [
  { duration: '30s', target: 4 },
  { duration: '4m', target: 4 },
  { duration: '30s', target: 0 },
];

// Estrés: se sube la carga por etapas hasta superar el límite del gateway.
const STRESS_STAGES = [
  { duration: '1m', target: 4 },
  { duration: '1m', target: 10 },
  { duration: '1m', target: 20 },
  { duration: '1m', target: 40 },
  { duration: '1m', target: 0 },
];

function buildThresholds() {
  const thresholds = {
    errores_reales: ['rate<0.01'],
    'http_req_duration{expected_response:true}': [`p(95)<${P95_LIMIT_MS}`],
  };
  for (const name of ENDPOINTS) {
    thresholds[`http_req_duration{endpoint:${name},expected_response:true}`] = [
      `p(95)<${P95_LIMIT_MS}`,
    ];
  }
  return thresholds;
}

export const options = {
  stages: SCENARIO === 'stress' ? STRESS_STAGES : LOAD_STAGES,
  // En estrés no se exigen umbrales: el objetivo es ver dónde se degrada.
  thresholds: SCENARIO === 'stress' ? {} : buildThresholds(),
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'max'],
};

function call(method, path, body, token, name) {
  const params = {
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
    },
    tags: { endpoint: name },
  };
  const url = `${BASE_URL}${path}`;
  const res =
    method === 'GET'
      ? http.get(url, params)
      : http.post(url, JSON.stringify(body), params);

  const ok = res.status >= 200 && res.status < 300;
  if (res.status === 429) {
    respuestas429.add(1);
  }
  erroresReales.add(!ok && res.status !== 429);
  check(res, { [`${name}: 2xx o 429`]: (r) => (r.status >= 200 && r.status < 300) || r.status === 429 });
  return res;
}

function today() {
  return new Date().toISOString().slice(0, 10);
}

function requests(token) {
  return [
    ['GET', '/api/users/me', null, 'users_me'],
    ['GET', '/api/complexes', null, 'complexes'],
    ['GET', `/api/notifications/unread-count?conjuntoId=${COMPLEX_ID}`, null, 'unread_count'],
    [
      'POST',
      `/api/complexes/${COMPLEX_ID}/visitor-invitations`,
      { visitorName: 'Carga k6', guestCount: 1, visitDate: today() },
      'visitor_invitation',
    ],
    [
      'POST',
      '/api/notifications/device-token',
      { fcmToken: 'k6-token', deviceId: 'k6-1', conjuntoId: COMPLEX_ID },
      'device_token',
    ],
  ].map(([method, path, body, name]) => ({ method, path, body, name, token }));
}

// Antes de la prueba se verifica que cada endpoint responda 2xx.
export function setup() {
  for (const token of TOKENS) {
    for (const r of requests(token)) {
      const res = call(r.method, r.path, r.body, r.token, r.name);
      if (res.status < 200 || res.status >= 300) {
        exec.test.abort(`Verificación previa fallida: ${r.name} devolvió ${res.status}`);
      }
    }
  }
}

export default function () {
  const token = TOKENS[(exec.vu.idInTest - 1) % TOKENS.length];
  for (const r of requests(token)) {
    call(r.method, r.path, r.body, r.token, r.name);
  }
  sleep(SLEEP_SECONDS);
}

export function handleSummary(data) {
  return {
    stdout: textSummary(data, { indent: ' ', enableColors: true }),
    [`resultados/resumen-${SCENARIO}.json`]: JSON.stringify(data, null, 2),
  };
}