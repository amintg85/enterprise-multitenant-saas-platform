import assert from 'node:assert/strict'
import { execFileSync, spawnSync } from 'node:child_process'

const base = process.env.AUDIT_BASE_URL || 'http://localhost:8180'
const standalone = process.env.COMPOSE_BIN || (spawnSync('docker', ['compose', 'version']).status === 0 ? null : 'docker-compose')
function compose(args, options) {
  return execFileSync(standalone || 'docker', standalone ? args : ['compose', ...args], options)
}
compose(['config', '-q'])

async function request(path, method = 'GET', body, token) {
  const response = await fetch(base + path, { method, headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'audit', ...(token ? { Authorization: `Bearer ${token}` } : {}) }, body: body ? JSON.stringify(body) : undefined })
  assert.ok(response.ok, `${method} ${path}: ${response.status}`)
  return response.status === 204 ? null : response.json()
}
const credentials = { email: 'owner@lumen.example', password: 'Nimbus-demo-2026!' }
let session = await request('/api/auth/login', 'POST', credentials)
const marker = `Persistence audit ${Date.now()}`
const customer = await request('/api/customers', 'POST', { name: marker, email: `persist-${Date.now()}@example.test`, company: 'Audit fixture', country: 'US', status: 'ACTIVE' }, session.accessToken)
const before = compose(['exec', '-T', 'postgres', 'psql', '-U', 'nimbus', '-d', 'nimbus', '-Atc', 'select count(*) from customers'], { encoding: 'utf8' }).trim()
compose(['restart', 'postgres', 'redis', 'api', 'web'], { stdio: 'inherit' })
let ready = false
for (let i = 0; i < 90; i++) {
  try { const response = await fetch(base + '/api/health'); if (response.ok && (await response.json()).status === 'ok') { ready = true; break } } catch {}
  await new Promise(resolve => setTimeout(resolve, 1000))
}
assert.ok(ready, 'Stack recovers after restart')
session = await request('/api/auth/login', 'POST', credentials)
const persisted = await request(`/api/customers/${customer.id}`, 'GET', undefined, session.accessToken)
assert.equal(persisted.customer?.name ?? persisted.name, marker)
const after = compose(['exec', '-T', 'postgres', 'psql', '-U', 'nimbus', '-d', 'nimbus', '-Atc', 'select count(*) from customers'], { encoding: 'utf8' }).trim()
assert.equal(after, before, 'Customer count survives restart')
await request(`/api/customers/${customer.id}`, 'DELETE', undefined, session.accessToken)
console.log(`PASS: ${before} persisted customer rows survived PostgreSQL/Redis/API/web restart; audit fixture cleaned up. Existing volumes retained.`)
