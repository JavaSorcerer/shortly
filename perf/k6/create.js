import http from 'k6/http';

import { check } from 'k6';

/**
 * Shortly create load test (docs/performance.md section 2, task P3).
 *
 * POST /api/v1/links must return 201 with a Location header and a shortCode.
 * Every request uses a unique URL, so each iteration performs a real INSERT.
 *
 * Configuration contract (docs/performance.md section 2):
 * - BASE_URL          target application (default http://localhost:8080)
 * - RATE              constant arrival rate, requests/s (default 50)
 * - DURATION          test duration (default 30s)
 * - PRE_ALLOCATED_VUS VUs pre-allocated for the arrival-rate executor (default 20)
 * - K6_RESULTS_DIR    output directory for the JSON summary (default perf/results)
 *
 * Note: this scenario intentionally grows the dataset (one row per request);
 * keep runs short or clean the database between runs.
 */

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const RATE = Number(__ENV.RATE || 50);
const DURATION = __ENV.DURATION || '30s';
const PRE_ALLOCATED_VUS = Number(__ENV.PRE_ALLOCATED_VUS || 20);
const RESULTS_DIR = __ENV.K6_RESULTS_DIR || 'perf/results';

export const options = {
  discardResponseBodies: false,
  summaryTrendStats: ['avg', 'min', 'med', 'p(50)', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    checks: ['rate>0.99'],
  },
  scenarios: {
    create: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: PRE_ALLOCATED_VUS,
      maxVUs: PRE_ALLOCATED_VUS * 4,
    },
  },
};

export default function () {
  const unique = `${__VU}-${__ITER}-${Date.now()}`;
  const res = http.post(
    `${BASE_URL}/api/v1/links`,
    JSON.stringify({ url: `https://example.com/perf/create/${unique}` }),
    {
      headers: { 'Content-Type': 'application/json' },
      tags: { name: 'create' },
    },
  );
  check(res, {
    'status is 201': (r) => r.status === 201,
    'shortCode returned': (r) => {
      const body = r.json();
      return body && typeof body.shortCode === 'string' && body.shortCode.length > 0;
    },
  });
}

export function handleSummary(data) {
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  const path = `${RESULTS_DIR}/create_${stamp}.json`;

  const report = {
    scenario: 'create',
    config: {
      baseUrl: BASE_URL,
      rate: RATE,
      duration: DURATION,
      preAllocatedVUs: PRE_ALLOCATED_VUS,
    },
    metrics: data.metrics,
  };

  // k6 v2: counter/gauge stats live under metric.values (count, rate, ...).
  const reqs = data.metrics.http_reqs && data.metrics.http_reqs.values ? data.metrics.http_reqs.values : {};
  const dropped = data.metrics.dropped_iterations && data.metrics.dropped_iterations.values
    ? data.metrics.dropped_iterations.values
    : {};
  const checks = data.metrics.checks && data.metrics.checks.values ? data.metrics.checks.values : {};

  return {
    [path]: JSON.stringify(report, null, 2),
    stdout: `
━━━ Shortly create load test ━━━
rate=${RATE}/s duration=${DURATION} vus=${PRE_ALLOCATED_VUS}
http_reqs:        ${reqs.count !== undefined ? reqs.count : 0}
req/s:            ${reqs.rate !== undefined ? reqs.rate.toFixed(2) : 'n/a'}
dropped iters:    ${dropped.count !== undefined ? dropped.count : 0}
create p50:       ${fmt(data.metrics.http_req_duration, 'p(50)')}
create p95:       ${fmt(data.metrics.http_req_duration, 'p(95)')}
create p99:       ${fmt(data.metrics.http_req_duration, 'p(99)')}
checks pass rate: ${checks.rate !== undefined ? (checks.rate * 100).toFixed(2) + '%' : 'n/a'}
JSON summary:     ${path}
`,
  };
}

function fmt(metric, stat) {
  if (!metric || !metric.values || metric.values[stat] === undefined || metric.values[stat] === null) {
    return 'n/a';
  }
  const ms = Number(metric.values[stat]);
  if (!Number.isFinite(ms)) {
    return 'n/a';
  }
  return ms < 1 ? `${(ms * 1000).toFixed(0)} µs` : `${ms.toFixed(2)} ms`;
}
