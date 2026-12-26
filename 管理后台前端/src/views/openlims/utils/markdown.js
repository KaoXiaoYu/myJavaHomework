import { marked } from 'marked'
import DOMPurify from 'dompurify'

let linkHookInstalled = false

function ensureLinkHook() {
  if (linkHookInstalled) return
  DOMPurify.addHook('afterSanitizeAttributes', (node) => {
    if (node.tagName === 'A') {
      node.setAttribute('target', '_blank')
      node.setAttribute('rel', 'noopener noreferrer nofollow')
    }
  })
  linkHookInstalled = true
}

/**
 * 流式输出时，模型可能刚输出到 "**重点" 或未闭合的代码块。
 * 仅对临时用于渲染的副本补齐成对标记，不修改消息原文；完成后的最终渲染仍以原文为准。
 */
function stabilizeStreamingMarkdown(source) {
  let text = source
  const fenceCount = (text.match(/```/g) || []).length
  if (fenceCount % 2 === 1) {
    text += '\n```'
  }
  const outsideFences = text.replace(/```[\s\S]*?```/g, '')
  if (((outsideFences.match(/\*\*/g) || []).length % 2) === 1) {
    text += '**'
  }
  if (((outsideFences.match(/~~/g) || []).length % 2) === 1) {
    text += '~~'
  }
  const outsideFencesForInline = text.replace(/```[\s\S]*?```/g, '')
  if (((outsideFencesForInline.match(/(?<!`)`(?!`)/g) || []).length % 2) === 1) {
    text += '`'
  }
  return text
}

/**
 * CommonMark 的强调分隔符规则：`**` 紧邻标点时可能既不算“左侧可开”也不算“右侧可闭”，
 * 典型如 `遵循**“先申请、后审批”**的基本顺序`。中文回答里这类写法很常见，严格解析会
 * 原样露出 `**`。这里只对成对加粗文本的首尾标点各补一个不可见零宽字符，让分隔符满足
 * flanking 规则；不改正文、不改代码段/行内代码，且重复调用结果不变。
 */
function relaxCjkStrongDelimiters(source) {
  const parts = source.split(/(```[\s\S]*?```|`[^`\n]+`)/g)
  return parts
    .map((part, index) => {
      if (index % 2 === 1) return part
      return part.replace(/\*\*([^*\n]+?)\*\*/g, (whole, inner) => {
        const lead = /^\p{P}/u.test(inner) ? '\u200b' : ''
        const tail = /\p{P}$/u.test(inner) ? '\u200b' : ''
        return lead || tail ? `**${lead}${inner}${tail}**` : whole
      })
    })
    .join('')
}

/**
 * 将 AI 回答渲染为经过清洗的 HTML。
 * - 支持 GFM 标题、强调、列表、引用、表格、代码块与链接
 * - 渲染前用 DOMPurify 清除脚本、事件属性与危险协议
 * - streaming=true 时自动补齐悬空的 ** / ~~ / ` / 代码围栏，避免流式阶段长时间露出原始标记
 * - 兼容中文标点紧邻 ** 的加粗写法（CommonMark flanking 边界）
 */
export function renderMarkdown(source, options = {}) {
  const raw = typeof source === 'string' ? source : ''
  if (!raw) return ''
  ensureLinkHook()
  const stabilized = options.streaming ? stabilizeStreamingMarkdown(raw) : raw
  const prepared = relaxCjkStrongDelimiters(stabilized)
  let html
  try {
    html = marked.parse(prepared, {
      gfm: true,
      breaks: true,
      async: false,
      headerIds: false,
      mangle: false
    })
  } catch (e) {
    // 极端情况下保底：纯文本转义后按换行显示，绝不把未处理内容直接作为 HTML 注入。
    const div = document.createElement('div')
    div.textContent = raw
    return div.innerHTML.replace(/\n/g, '<br>')
  }
  return DOMPurify.sanitize(html, {
    USE_PROFILES: { html: true },
    ADD_ATTR: ['target', 'rel'],
    FORBID_TAGS: ['style', 'form', 'input', 'button', 'textarea', 'select', 'iframe', 'object', 'embed']
  })
}

/** 供组件复用：同一条已完成内容只解析一次，避免列表重渲染时重复解析长回答。 */
export function createMarkdownRenderer(limit = 120) {
  const cache = new Map()
  return function render(source, streaming = false) {
    const raw = typeof source === 'string' ? source : ''
    if (!raw) return ''
    const key = `${streaming ? '1' : '0'}\u0000${raw}`
    const cached = cache.get(key)
    if (cached !== undefined) {
      // 命中后移到队尾，近似 LRU。
      cache.delete(key)
      cache.set(key, cached)
      return cached
    }
    const html = renderMarkdown(raw, { streaming })
    cache.set(key, html)
    while (cache.size > limit) {
      const oldest = cache.keys().next().value
      cache.delete(oldest)
    }
    return html
  }
}
