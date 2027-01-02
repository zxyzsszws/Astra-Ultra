import http from 'node:http'

// This is intentionally a local-only, dependency-free OpenAI Chat Completions stub.  It is for
// the manual Spring/Browser smoke test only; it is not part of the production image or CI path.
const HOST = '127.0.0.1'
const PORT = 18481
const MAX_BODY_BYTES = 1024 * 1024
const DEFAULT_MODEL = 'astra-live-stub'

const toolArguments = {
  eventId: 2,
  text: '核对三条专线复测结果',
  ownerId: 11,
  dueText: '2026-12-31',
  sourceMessageIds: [803],
}

function jsonResponse(response, status, body) {
  const payload = JSON.stringify(body)
  response.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(payload),
    'cache-control': 'no-store',
  })
  response.end(payload)
}

function writeSse(response, payload) {
  response.write(`data: ${JSON.stringify(payload)}\n\n`)
}

function completionChunk(model, delta, finishReason = null) {
  return {
    id: 'chatcmpl-astra-live-stub',
    object: 'chat.completion.chunk',
    created: Math.floor(Date.now() / 1000),
    model,
    choices: [{ index: 0, delta, finish_reason: finishReason }],
  }
}

function completionJson(model, message, finishReason = 'stop') {
  return {
    id: 'chatcmpl-astra-live-stub',
    object: 'chat.completion',
    created: Math.floor(Date.now() / 1000),
    model,
    choices: [{ index: 0, message, finish_reason: finishReason }],
    usage: { prompt_tokens: 0, completion_tokens: 0, total_tokens: 0 },
  }
}

function hasCreateTask(tools) {
  return (
    Array.isArray(tools) &&
    tools.some((tool) => tool?.function?.name === 'create_task' || tool?.name === 'create_task')
  )
}

function hasToolTranscript(messages) {
  return Array.isArray(messages) && messages.some((message) => message?.role === 'tool')
}

function lastToolContent(messages) {
  if (!Array.isArray(messages)) return ''
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    if (messages[index]?.role === 'tool') return String(messages[index].content ?? '')
  }
  return ''
}

function lastUserContent(messages) {
  if (!Array.isArray(messages)) return ''
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    if (messages[index]?.role === 'user') return String(messages[index].content ?? '')
  }
  return ''
}

function responsePlan(body) {
  const model = typeof body.model === 'string' && body.model.trim() ? body.model.trim() : DEFAULT_MODEL
  const messages = Array.isArray(body.messages) ? body.messages : []
  // Test-only probe: a Skill that allows only a read tool must still reject a
  // write-tool call chosen by the model.  The special marker makes this local
  // stub propose create_task even when the runtime did not offer that tool.
  const input = lastUserContent(messages)
  const forcedToolProbe = input.includes('M4越权演练')
  if (input.startsWith('{') && !body.tools?.length) {
    const batch = JSON.parse(input)
    if (['MAP', 'REDUCE'].includes(batch.phase) && batch.items?.length) {
      const first = batch.items[0]
      return { model, delayMs: 550, text: JSON.stringify({
        summary: '现场已复测，等待核对结果。', sourceIds: [first.id ?? first.sourceIds[0]],
      }) }
    }
  }
  if (input.includes('联调摘要审批')) {
    const calls = messages.filter(message => message.role === 'tool').length
    if (!calls) return { model, toolCall: {
      id: 'call_summary', name: 'summarize_conversation',
      arguments: JSON.stringify({ conversationId: 4, range: 'ALL' }),
    } }
    if (calls === 1) return { model, toolCall: {
      id: 'call_create', name: 'create_task',
      arguments: JSON.stringify({ ...toolArguments, dueText: '2027-01-08' }),
    } }
    return { model, text: '联调审批流程已结束。' }
  }

  // The first real Agent call proposes the one valid, visible seeded task.  Once Spring feeds the
  // approval result back as a tool transcript, the next call is a normal terminal answer.  This
  // makes approve, reject, cancel/retry, and duplicate approval clicks exercise Spring's real
  // state machine rather than a browser-side fixture.
  if ((hasCreateTask(body.tools) || forcedToolProbe) && !hasToolTranscript(messages)) {
    return {
      model,
      delayMs: lastUserContent(messages).includes('延时') ? 4000 : 0,
      toolCall: {
        id: 'call_astra_live_create_task',
        name: 'create_task',
        arguments: JSON.stringify(toolArguments),
      },
    }
  }

  const transcript = lastToolContent(messages)
  if (/已创建任务/.test(transcript)) {
    return { model, text: '已确认并创建任务，后续将按期限核对三条专线复测结果。' }
  }
  if (/未执行|取消|过期|失效/.test(transcript)) {
    return { model, text: '未执行创建操作，没有新增任务。' }
  }
  return { model, text: 'Stub LLM 已收到请求。' }
}

function sleep(milliseconds) {
  return new Promise((resolve) => setTimeout(resolve, milliseconds))
}

async function sendCompletion(response, body) {
  const plan = responsePlan(body)
  if (plan.delayMs && !response.destroyed) await sleep(plan.delayMs)
  if (response.destroyed) return
  const wantsStream = body.stream !== false
  if (!wantsStream) {
    if (plan.toolCall) {
      jsonResponse(
        response,
        200,
        completionJson(
          plan.model,
          {
            role: 'assistant',
            content: null,
            tool_calls: [
              {
                id: plan.toolCall.id,
                type: 'function',
                function: { name: plan.toolCall.name, arguments: plan.toolCall.arguments },
              },
            ],
          },
          'tool_calls',
        ),
      )
      return
    }
    jsonResponse(response, 200, completionJson(plan.model, { role: 'assistant', content: plan.text }))
    return
  }

  response.writeHead(200, {
    'content-type': 'text/event-stream; charset=utf-8',
    'cache-control': 'no-cache, no-transform',
    connection: 'keep-alive',
    'x-accel-buffering': 'no',
  })
  if (plan.toolCall) {
    writeSse(
      response,
      completionChunk(plan.model, {
        role: 'assistant',
        tool_calls: [
          {
            index: 0,
            id: plan.toolCall.id,
            type: 'function',
            function: { name: plan.toolCall.name, arguments: plan.toolCall.arguments },
          },
        ],
      }),
    )
    writeSse(response, completionChunk(plan.model, {}, 'tool_calls'))
  } else {
    const text = plan.text
    const midpoint = Math.max(1, Math.ceil(text.length / 2))
    writeSse(response, completionChunk(plan.model, { role: 'assistant', content: text.slice(0, midpoint) }))
    writeSse(response, completionChunk(plan.model, { content: text.slice(midpoint) }))
    writeSse(response, completionChunk(plan.model, {}, 'stop'))
  }
  response.write('data: [DONE]\n\n')
  response.end()
}

function readBody(request) {
  return new Promise((resolve, reject) => {
    let size = 0
    const chunks = []
    request.on('data', (chunk) => {
      size += chunk.length
      if (size > MAX_BODY_BYTES) {
        reject(new Error('request body too large'))
        request.destroy()
        return
      }
      chunks.push(chunk)
    })
    request.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')))
    request.on('error', reject)
  })
}

const server = http.createServer(async (request, response) => {
  const path = new URL(request.url ?? '/', `http://${HOST}:${PORT}`).pathname

  if (request.method === 'GET' && path === '/health') {
    jsonResponse(response, 200, { status: 'UP', model: DEFAULT_MODEL })
    return
  }
  if (request.method !== 'POST' || !path.endsWith('/chat/completions')) {
    jsonResponse(response, 404, { error: { message: 'Not found', type: 'invalid_request_error' } })
    return
  }

  try {
    const raw = await readBody(request)
    const body = JSON.parse(raw)
    if (!body || typeof body !== 'object' || Array.isArray(body)) {
      throw new Error('request body must be a JSON object')
    }
    await sendCompletion(response, body)
  } catch (error) {
    if (!response.headersSent) {
      jsonResponse(response, 400, {
        error: {
          message: error instanceof Error ? error.message : 'invalid JSON',
          type: 'invalid_request_error',
        },
      })
    }
  }
})

server.on('error', (error) => {
  console.error(`Stub LLM failed to listen on http://${HOST}:${PORT}: ${error.message}`)
  process.exitCode = 1
})

server.listen(PORT, HOST, () => {
  console.log(`Stub LLM listening on http://${HOST}:${PORT}`)
})

function shutdown() {
  server.close(() => process.exit(0))
}

process.once('SIGINT', shutdown)
process.once('SIGTERM', shutdown)
