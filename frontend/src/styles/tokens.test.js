import { readFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { execPath } from 'node:process'
import { fileURLToPath } from 'node:url'
import { expect, it } from 'vitest'

const css = readFileSync(new URL('./tokens.css', import.meta.url), 'utf8')

function readVariables(source) {
  return Object.fromEntries(
    [...source.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map(([, name, value]) => [name, value.trim()]),
  )
}

const variables = readVariables(css)

it('keeps the generated stylesheet in sync with the approved design tokens', () => {
  const generator = fileURLToPath(new URL('../../scripts/tokens.mjs', import.meta.url))
  expect(() => execFileSync(execPath, [generator, '--check'])).not.toThrow()
})

it('maps the design token primitives to kebab-case CSS variables', () => {
  expect(variables).toMatchObject({
    '--color-bg-page': '#F2F4F8',
    '--color-text-primary': '#182132',
    '--color-brand-primary': '#1B63E0',
    '--color-border-default': '#E3E8EF',
    '--color-focus-ring': 'rgba(27, 99, 224, 0.14)',
    '--color-status-danger-base': '#A8342A',
    '--font-family-sans':
      '"Microsoft YaHei", "PingFang SC", "Segoe UI", system-ui, -apple-system, sans-serif',
    '--font-size-13-5': '13.5px',
    '--space-12': '12px',
    '--radius-md': '10px',
    '--layout-rail-width': '212px',
    '--size-modal-source': '720px',
    '--type-code-font-family': 'var(--font-family-mono)',
    '--shadow-pop': '0 18px 44px rgba(15, 23, 42, 0.18)',
  })
})

it('exposes semantic type, state, and motion tokens for direct use', () => {
  expect(variables).toMatchObject({
    '--type-page-title-font-size': '20px',
    '--type-page-title-color': 'var(--color-text-primary)',
    '--tone-danger-bg': '#FCECEA',
    '--tone-danger-fg': '#A8342A',
    '--status-map-agent-run-waiting-approval': 'warn',
    '--motion-duration-fast': '150ms',
    '--z-index-modal': '100',
  })
})

it('maps Element Plus theme variables back to Astra tokens without body styles', () => {
  expect(variables).toMatchObject({
    '--el-color-primary': 'var(--color-brand-primary)',
    '--el-color-success': 'var(--color-status-ok-base)',
    '--el-color-warning': 'var(--color-status-warn-base)',
    '--el-color-danger': 'var(--color-status-danger-solid)',
    '--el-text-color-primary': 'var(--color-text-primary)',
    '--el-border-color': 'var(--color-border-default)',
    '--el-bg-color': 'var(--color-bg-canvas)',
    '--el-font-family': 'var(--font-family-sans)',
  })
  expect(css).not.toMatch(/(?:^|\n)\s*body\s*\{/)
})
