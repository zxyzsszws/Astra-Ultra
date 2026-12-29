import assert from 'node:assert/strict'
import { readFileSync, writeFileSync } from 'node:fs'
import { parse } from 'yaml'
import openapiTS, { astToString } from 'openapi-typescript'

const read = path => readFileSync(path, 'utf8').replaceAll('\r\n', '\n')
const spec = parse(read('../docs/openapi.yaml'))
const schemas = spec.components.schemas
const paths = spec.paths
let refs = 0
function resolve(ref) {
  assert.ok(ref.startsWith('#/'), ref)
  const value = ref.slice(2).split('/').reduce((obj, key) => obj?.[key], spec)
  assert.ok(value, 'Unresolved ' + ref)
  return value
}
function walk(obj) {
  if (!obj || typeof obj !== 'object') return
  if (obj.$ref) {
    assert.deepEqual(Object.keys(obj), ['$ref'], 'OpenAPI 3.0 ignores siblings of ' + obj.$ref)
    resolve(obj.$ref)
    refs++
  }
  if (obj.required instanceof Array) {
    for (const key of obj.required) assert.ok(obj.properties[key], 'Undefined field ' + key)
  }
  Object.values(obj).forEach(walk)
}
walk(spec)
const ids = new Set()
for (const [path, methods] of Object.entries(paths)) {
  for (const op of Object.values(methods)) {
    assert.ok(op.operationId && !ids.has(op.operationId), path)
    ids.add(op.operationId)
    const params = (op.parameters ?? []).map(p => p.$ref ? resolve(p.$ref) : p)
    const names = params.filter(p => p.in === 'path' && p.required).map(p => p.name)
    assert.deepEqual(names.sort(), [...path.matchAll(/\{(\w+)}/g)].map(m => m[1]).sort(), path)
  }
}
for (const path of ['/api/conversations', '/api/chat/stream']) {
  assert.equal(paths[path].get.responses['403'].$ref, '#/components/responses/Forbidden')
}
assert.ok(paths['/api/workbench/conversations/{conversationId}/questions'].get)
assert.equal(schemas.ConversationDetail.properties.relatedQuestions, undefined)
assert.ok(schemas.WorkbenchDetail.required.includes('sources'))
const itemType = '#/components/schemas/WorkbenchItemType'
assert.deepEqual(schemas.WorkbenchItemType.enum, ['event', 'question'])
for (const model of [schemas.WorkbenchEventSummary, schemas.WorkbenchDetail]) {
  assert.equal(model.properties.itemType.$ref, itemType)
}
assert.equal(paths['/api/workbench/items/{itemType}/{itemId}'].get.parameters[0].schema.$ref, itemType)
assert.ok(schemas.WorkbenchEventPage.required.includes('counts'))
assert.equal(schemas.SendMessageRequest.properties.questionId, undefined)
assert.equal(schemas.SendMessageRequest.additionalProperties, false)
for (const path of ['/api/conversations/{conversationId}/messages', '/api/workbench/replies']) {
  const op = paths[path].post
  assert.ok(op.parameters.some(p => p.$ref === '#/components/parameters/IdempotencyKey'))
  assert.ok(op.responses['409'])
}
const events = schemas.AgentTraceEvent.oneOf.map(ref => {
  const event = resolve(ref.$ref)
  assert.ok(['type', 'payload', 'seq', 'runId', 'createdAt'].every(k => event.required.includes(k)))
  assert.equal(resolve(event.properties.payload.$ref).additionalProperties, false)
  return event.properties.type.enum[0]
})
assert.equal(new Set(events).size, 10)
for (const [module, pkg, name] of [
  ['core', 'api', 'AuditAction'], ['core', 'api', 'AuditTarget'], ['common', 'error', 'ErrorCode']
]) {
  const file = '../backend/astra-' + module + '/src/main/java/com/astra/' + module + '/' + pkg + '/' + name + '.java'
  const constants = [...read(file).matchAll(/^  ([A-Z_]+)(?=[(,\n])/gm)].map(m => m[1])
  assert.deepEqual(constants.sort(), schemas[name].enum.filter(Boolean).sort(), file)
}

const file = 'src/api/generated.d.ts'
const types = astToString(await openapiTS(spec))
if (process.argv.includes('--write')) writeFileSync(file, types)
else assert.ok(read(file) === types, 'Stale API types. Run npm run api:generate.')
console.log(ids.size, 'operations,', Object.keys(schemas).length, 'schemas,', refs, 'references')
