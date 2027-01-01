import fs from 'node:fs'

const designTokensUrl = new URL('../../docs/design-tokens.json', import.meta.url)
const outputUrl = new URL('../src/styles/tokens.css', import.meta.url)
const designTokens = JSON.parse(fs.readFileSync(designTokensUrl, 'utf8'))
const lines = [
  '/* Astra Design Tokens: generated from docs/design-tokens.json. */',
  '/* Keep component styles on these variables; do not add global body rules here. */',
  ':root {',
]

const metadataKeys = new Set(['$meta', 'note', 'dataLimits', 'reducedMotion'])

function kebab(value) {
  return String(value)
    .replace(/([A-Z]+)([A-Z][a-z])/g, '$1-$2')
    .replace(/([a-z0-9])([A-Z])/g, '$1-$2')
    .replace(/[._\s]+/g, '-')
    .replace(/[^a-zA-Z0-9-]/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-|-$/g, '')
    .toLowerCase()
}

function cssName(path) {
  return `--${path.map(kebab).join('-')}`
}

function isReference(value) {
  return typeof value === 'string' && /^(?:color|font|tone)(?:\.[A-Za-z0-9_-]+)+$/.test(value)
}

function formatValue(value, path) {
  if (path.join('.') === 'type.code.fontFamily' && value === 'mono') return 'var(--font-family-mono)'
  if (isReference(value)) return `var(--${value.split('.').map(kebab).join('-')})`
  if (path.join('.') === 'radius.semantic.bubble' && typeof value === 'string') {
    return value.replace(/\s*（.*?）/g, '').trim()
  }
  if (typeof value === 'number') {
    const root = path[0]
    const group = path[1]
    const leaf = path[path.length - 1]
    const dimension =
      (root === 'font' && group === 'size') ||
      root === 'space' ||
      root === 'radius' ||
      root === 'size' ||
      root === 'layout' ||
      root === 'breakpoint' ||
      root === 'borderWidth' ||
      (root === 'type' && leaf === 'fontSize')
    return dimension ? `${value}px` : String(value)
  }
  if (Array.isArray(value)) return value.join(', ')
  return String(value)
}

function emit(path, value) {
  lines.push(`  ${cssName(path)}: ${formatValue(value, path)};`)
}

function walk(value, path) {
  if (value === null || value === undefined) return
  if (Array.isArray(value)) {
    if (value.every((item) => ['string', 'number'].includes(typeof item))) emit(path, value)
    return
  }
  if (typeof value !== 'object') {
    emit(path, value)
    return
  }
  if (Object.prototype.hasOwnProperty.call(value, 'value')) {
    emit(path, value.value)
  }
  for (const [key, child] of Object.entries(value)) {
    // Only leaf metadata is excluded. size.modal.source is a numeric width.
    if (key === 'source' && typeof child === 'string') continue
    if (key === 'value' || metadataKeys.has(key)) continue
    walk(child, path.concat(key))
  }
}

for (const [key, value] of Object.entries(designTokens)) {
  if (metadataKeys.has(key)) continue
  lines.push(`  /* ${key} */`)
  walk(value, [key])
}

const elementPlusMappings = {
  '--el-color-primary': 'var(--color-brand-primary)',
  '--el-color-primary-light-3': 'var(--color-brand-primary-hover)',
  '--el-color-primary-light-5': 'var(--color-brand-primary-soft)',
  '--el-color-primary-light-7': 'var(--color-brand-primary-soft-hover)',
  '--el-color-primary-light-8': 'var(--color-brand-primary-soft)',
  '--el-color-primary-light-9': 'var(--color-brand-primary-soft)',
  '--el-color-primary-dark-2': 'var(--color-brand-primary-hover)',
  '--el-color-success': 'var(--color-status-ok-base)',
  '--el-color-success-light-3': 'var(--color-status-ok-base)',
  '--el-color-success-light-5': 'var(--color-status-ok-soft)',
  '--el-color-success-light-7': 'var(--color-status-ok-soft)',
  '--el-color-success-light-8': 'var(--color-status-ok-soft)',
  '--el-color-success-light-9': 'var(--color-status-ok-soft)',
  '--el-color-success-dark-2': 'var(--color-status-ok-base)',
  '--el-color-warning': 'var(--color-status-warn-base)',
  '--el-color-warning-light-3': 'var(--color-status-warn-base)',
  '--el-color-warning-light-5': 'var(--color-status-warn-soft)',
  '--el-color-warning-light-7': 'var(--color-status-warn-soft)',
  '--el-color-warning-light-8': 'var(--color-status-warn-soft)',
  '--el-color-warning-light-9': 'var(--color-status-warn-soft)',
  '--el-color-warning-dark-2': 'var(--color-status-warn-base)',
  '--el-color-danger': 'var(--color-status-danger-solid)',
  '--el-color-danger-light-3': 'var(--color-status-danger-base)',
  '--el-color-danger-light-5': 'var(--color-status-danger-soft)',
  '--el-color-danger-light-7': 'var(--color-status-danger-soft)',
  '--el-color-danger-light-8': 'var(--color-status-danger-soft)',
  '--el-color-danger-light-9': 'var(--color-status-danger-soft)',
  '--el-color-danger-dark-2': 'var(--color-status-danger-solid-hover)',
  '--el-color-info': 'var(--color-status-info-base)',
  '--el-color-info-light-3': 'var(--color-status-info-base)',
  '--el-color-info-light-5': 'var(--color-status-info-soft)',
  '--el-color-info-light-7': 'var(--color-status-info-soft)',
  '--el-color-info-light-8': 'var(--color-status-info-soft)',
  '--el-color-info-light-9': 'var(--color-status-info-soft)',
  '--el-color-info-dark-2': 'var(--color-status-info-base)',
  '--el-color-white': 'var(--color-text-inverse)',
  '--el-text-color-primary': 'var(--color-text-primary)',
  '--el-text-color-regular': 'var(--color-text-secondary)',
  '--el-text-color-secondary': 'var(--color-text-tertiary)',
  '--el-text-color-placeholder': 'var(--color-text-placeholder)',
  '--el-text-color-disabled': 'var(--color-text-disabled)',
  '--el-border-color': 'var(--color-border-default)',
  '--el-border-color-light': 'var(--color-border-subtle)',
  '--el-border-color-lighter': 'var(--color-border-subtle)',
  '--el-border-color-extra-light': 'var(--color-bg-skeleton)',
  '--el-border-color-dark': 'var(--color-border-strong)',
  '--el-border-color-darker': 'var(--color-border-strong)',
  '--el-fill-color': 'var(--color-bg-subtle)',
  '--el-fill-color-light': 'var(--color-bg-hover)',
  '--el-fill-color-lighter': 'var(--color-bg-input-subtle)',
  '--el-fill-color-extra-light': 'var(--color-bg-table-head)',
  '--el-fill-color-dark': 'var(--color-bg-selected)',
  '--el-fill-color-darker': 'var(--color-border-strong)',
  '--el-fill-color-blank': 'var(--color-bg-canvas)',
  '--el-bg-color': 'var(--color-bg-canvas)',
  '--el-bg-color-page': 'var(--color-bg-page)',
  '--el-bg-color-overlay': 'var(--color-bg-card)',
  '--el-mask-color': 'var(--color-overlay-mask)',
  '--el-font-family': 'var(--font-family-sans)',
  '--el-font-size-extra-large': 'var(--font-size-18)',
  '--el-font-size-large': 'var(--font-size-16)',
  '--el-font-size-medium': 'var(--font-size-14)',
  '--el-font-size-base': 'var(--font-size-14)',
  '--el-font-size-small': 'var(--font-size-13)',
  '--el-font-size-extra-small': 'var(--font-size-12)',
  '--el-font-line-height-primary': 'var(--font-line-height-normal)',
  '--el-border-radius-base': 'var(--radius-semantic-input)',
  '--el-border-radius-small': 'var(--radius-sm)',
  '--el-border-radius-round': 'var(--radius-pill)',
  '--el-border-radius-circle': 'var(--radius-pill)',
  '--el-box-shadow': 'var(--shadow-sm)',
  '--el-box-shadow-light': 'var(--shadow-xs)',
  '--el-box-shadow-lighter': 'var(--shadow-xs)',
  '--el-box-shadow-dark': 'var(--shadow-pop)',
  '--el-disabled-bg-color': 'var(--color-bg-disabled)',
  '--el-disabled-text-color': 'var(--color-text-disabled)',
  '--el-disabled-border-color': 'var(--color-border-subtle)',
  '--el-component-size-large': 'var(--size-control-lg)',
  '--el-component-size': 'var(--size-control-md)',
  '--el-component-size-small': 'var(--size-control-sm)',
  '--el-transition-duration': 'var(--motion-duration-base)',
  '--el-transition-duration-fast': 'var(--motion-duration-fast)',
  '--el-transition-function-ease-in-out': 'var(--motion-easing-standard)',
  '--el-transition-function-fast-bezier': 'var(--motion-easing-enter)',
}

lines.push('  /* Element Plus theme */')
for (const [name, value] of Object.entries(elementPlusMappings)) lines.push(`  ${name}: ${value};`)
lines.push('}', '')
const css = lines.join('\n')
if (process.argv.includes('--check')) {
  if (fs.readFileSync(outputUrl, 'utf8').replaceAll('\r\n', '\n') !== css) {
    throw new Error('Design tokens changed. Run node scripts/tokens.mjs.')
  }
} else {
  fs.writeFileSync(outputUrl, css)
}
