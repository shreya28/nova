// k6 load test against the production-style stack (http://localhost:8088), with a throwaway account per run.
//   docker run --rm -i --add-host=host.docker.internal:host-gateway -e BASE=http://host.docker.internal:8088 grafana/k6 run - < loadtest/nova.js
// It exercises the everyday API (reads plus task writes); teardown deletes the throwaway accounts and their data. It deliberately skips AI answers, which run on the local
// model and are limited by this machine's CPU, not by NOVA.
import http from 'k6/http'
import { check, group, sleep } from 'k6'

const BASE = __ENV.BASE || 'http://localhost:8088'
const json = { headers: { 'Content-Type': 'application/json' } }

export const options = {
  scenarios: {
    steady: { executor: 'ramping-vus', startVUs: 0, stages: [{ duration: '30s', target: 20 }, { duration: '2m', target: 20 }, { duration: '20s', target: 0 }] },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{kind:read}': ['p(95)<300'],
    'http_req_duration{kind:write}': ['p(95)<500'],
    checks: ['rate>0.99'],
  },
}

// One throwaway account per virtual user, created once in setup.
export function setup() {
  const users = []
  const run = Date.now()
  for (let i = 0; i < 20; i++) {
    const email = `k6-${run}-${i}@example.test`
    const password = `k6-pass-${run}-${i}-x9`
    const r = http.post(`${BASE}/api/v1/auth/register`, JSON.stringify({ email, password, displayName: `Load ${i}`, timezone: 'Asia/Kolkata' }), json)
    check(r, { registered: (x) => x.status === 201 })
    users.push({ token: r.json('accessToken') })
  }
  return { users }
}

export default function (data) {
  const u = data.users[(__VU - 1) % data.users.length]
  // Access tokens last 15 minutes; the whole run takes under 3.
  const auth = { headers: { Authorization: `Bearer ${u.token}`, 'Content-Type': 'application/json' } }
  const read = (path) => http.get(`${BASE}${path}`, Object.assign({ tags: { kind: 'read', name: path } }, auth))

  group('dashboard reads', () => {
    for (const p of ['/api/v1/tasks', '/api/v1/finance/summary', '/api/v1/notifications', '/api/v1/automations', '/api/v1/activity']) {
      const r = read(p)
      check(r, { [`${p} ok`]: (x) => x.status === 200 })
    }
  })
  group('task write', () => {
    const r = http.post(`${BASE}/api/v1/tasks`, JSON.stringify({ title: `Load test task ${__ITER}`, priority: 2 }), Object.assign({ tags: { kind: 'write', name: 'POST /tasks' } }, auth))
    check(r, { 'task created': (x) => x.status === 201 })
  })
  sleep(1)
}

// Delete the throwaway accounts (and everything they created) so runs don't pile up test data or end up in backups.
export function teardown(data) {
  for (const u of data.users) {
    const r = http.del(`${BASE}/api/v1/me`, null, { headers: { Authorization: `Bearer ${u.token}` } })
    check(r, { 'account deleted': (x) => x.status === 204 })
  }
}
