import http from 'k6/http';

import { check } from 'k6';

/**
 * Shortly redirect load test (docs/performance.md section 2, task P3).
 *
 * Priority workload: GET /{code} must return 302 with a Location header.
 *
 * Configuration contract (docs/performance.md section 2):
 * - BASE_URL          target application (default http://localhost:8080)
 * - RATE              constant arrival rate, requests/s (default 200)
 * - DURATION          test duration, e.g. 30s, 2m (default 30s)
 * - PRE_ALLOCATED_VUS VUs pre-allocated for the arrival-rate executor (default 50)
 * - PROFILE           constant (default) | ramping
 * - RAMP_STAGES       ramping profile stages as "duration:target,..."
 *                     (default "15s:RATE/2,DURATION:RATE")
 * - SETUP_LINKS       links created in setup() and re-read by VUs (default 500)
 * - K6_RESULTS_DIR    output directory for the JSON summary (default perf/results)
 *
 * Baselines were measured with the grafana/k6 Docker image (see
 * docs/performance.md section 1 for the exact version).
 *
 * Latency is measured open-loop: the arrival-rate executor keeps the request
 * pace independent of client saturation; capacity limits show up as
 * dropped_iterations instead of inflated latencies.
 */

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const RATE = Number(__ENV.RATE || 200);
const DURATION = __ENV.DURATION || '30s';
const PRE_ALLOCATED_VUS = Number(__ENV.PRE_ALLOCATED_VUS || 50);
const PROFILE = (__ENV.PROFILE || 'constant').toLowerCase();
const SETUP_LINKS = Number(__ENV.SETUP_LINKS || 500);
const RAMP_STAGES = __ENV.RAMP_STAGES || `15s:${Math.floor(RATE / 2)},${DURATION}:${RATE}`;
const RESULTS_DIR = __ENV.K6_RESULTS_DIR || 'perf/results';

const redirectScenario = {
  executor: PROFILE === 'ramping' ? 'ramping-arrival-rate' : 'constant-arrival-rate',
  preAllocatedVUs: PRE_ALLOCATED_VUS,
  maxVUs: PRE_ALLOCATED_VUS * 4,
};
if (PROFILE === 'ramping') {
  redirectScenario.startRate = 0;
  redirectScenario.timeUnit = '1s';
  redirectScenario.stages = RAMP_STAGES.split(',').map((stage) => {
    const parts = stage.trim().split(':');
    return { duration: parts[0], target: Number(parts[1]) };
  });
} else {
  redirectScenario.rate = RATE;
  redirectScenario.timeUnit = '1s';
  redirectScenario.duration = DURATION;
}

export const options = {
  // setup() must read the created links' shortCode bodies, so response bodies
  // are not discarded globally. The 302 response itself has no body.
  summaryTrendStats: ['avg', 'min', 'med', 'p(50)', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    // Run guard only, not the NFR-01 target: a run with >1% failed redirects
    // fails with a non-zero exit code so regressions are impossible to overlook.
    checks: ['rate>0.99'],
  },
  scenarios: {
    redirect: redirectScenario,
  },
};

export function setup() {
  const runId = Date.now();
  const codes = [];

  // Pre-create the redirect workload: setup() runs once, VUs only ever GET.
  for (let i = 0; i < SETUP_LINKS; i++) {
    const res = http.post(
      `${BASE_URL}/api/v1/links`,
      JSON.stringify({ url: `https://example.com/perf/redirect/${runId}/${i}` }),
      {
        headers: { 'Content-Type': 'application/json' },
        tags: { name: 'setup-create' },
      },
    );
    const ok = check(res, { 'setup: create returned 201': (r) => r.status === 201 });
    if (!ok || !res.body) {
      throw new Error(
        `setup failed at link ${i}: status=${res.status} body=${res.body ? 'present' : 'null'}`,
      );
    }
    codes.push(res.json('shortCode'));
  }

  if (codes.some((code) => !code)) {
    throw new Error(`setup failed: expected ${SETUP_LINKS} links, could not create them`);
  }
  return { codes };
}

export default function (data) {
  const code = data.codes[Math.floor(Math.random() * data.codes.length)];
  // redirects: 0 — measure THIS service's 302, do not follow the Location.
  const res = http.get(`${BASE_URL}/${code}`, {
    tags: { name: 'redirect' },
    redirects: 0,
  });
  check(res, {
    'status is 302': (r) => r.status === 302,
  });
}

export function handleSummary(data) {
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  const path = `${RESULTS_DIR}/redirect_${stamp}.json`;

  const report = {
    scenario: 'redirect',
    config: {
      baseUrl: BASE_URL,
      profile: PROFILE,
      rate: RATE,
      duration: DURATION,
      preAllocatedVUs: PRE_ALLOCATED_VUS,
      setupLinks: SETUP_LINKS,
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
━━━ Shortly redirect load test ━━━
profile=${PROFILE} rate=${RATE}/s duration=${DURATION} vus=${PRE_ALLOCATED_VUS}
http_reqs:        ${reqs.count !== undefined ? reqs.count : 0}
req/s:            ${reqs.rate !== undefined ? reqs.rate.toFixed(2) : 'n/a'}
dropped iters:    ${dropped.count !== undefined ? dropped.count : 0}
redirect p50:     ${fmt(data.metrics.http_req_duration, 'p(50)')}
redirect p95:     ${fmt(data.metrics.http_req_duration, 'p(95)')}
redirect p99:     ${fmt(data.metrics.http_req_duration, 'p(99)')}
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
