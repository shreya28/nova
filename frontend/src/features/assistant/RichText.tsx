import { Fragment, type ReactNode } from 'react'

/**
 * Renders a small, safe subset of Markdown that models commonly produce (paragraphs, bullet and numbered lists,
 * **bold**, `code`) plus citation markers like [1]. Never uses innerHTML.
 */
export function RichText({ text, onCite }: { text: string; onCite?: (n: number) => void }) {
  const blocks = text.replace(/\r\n/g, '\n').split(/\n{2,}/)
  return (
    <div className="space-y-2">
      {blocks.map((block, i) => {
        const lines = block.split('\n')
        if (lines.every((l) => /^\s*[-*•]\s+/.test(l))) {
          return (
            <ul key={i} className="list-disc space-y-1 pl-5">
              {lines.map((l, j) => (
                <li key={j}>{inline(l.replace(/^\s*[-*•]\s+/, ''), onCite)}</li>
              ))}
            </ul>
          )
        }
        if (lines.every((l) => /^\s*\d+[.)]\s+/.test(l))) {
          return (
            <ol key={i} className="list-decimal space-y-1 pl-5">
              {lines.map((l, j) => (
                <li key={j}>{inline(l.replace(/^\s*\d+[.)]\s+/, ''), onCite)}</li>
              ))}
            </ol>
          )
        }
        return (
          <p key={i}>
            {lines.map((l, j) => (
              <Fragment key={j}>
                {j > 0 && <br />}
                {inline(l.replace(/^#{1,6}\s+/, ''), onCite)}
              </Fragment>
            ))}
          </p>
        )
      })}
    </div>
  )
}

function inline(s: string, onCite?: (n: number) => void): ReactNode[] {
  const out: ReactNode[] = []
  const re = /(\*\*[^*]+\*\*|`[^`]+`|\[\d{1,2}\])/g
  let last = 0
  let m: RegExpExecArray | null
  let k = 0
  while ((m = re.exec(s))) {
    if (m.index > last) out.push(s.slice(last, m.index))
    const t = m[0]
    if (t.startsWith('**')) out.push(<strong key={k++} className="font-semibold text-fg">{t.slice(2, -2)}</strong>)
    else if (t.startsWith('`')) out.push(<code key={k++} className="rounded bg-surface-2 px-1 py-0.5 text-[12px]">{t.slice(1, -1)}</code>)
    else {
      const n = Number(t.slice(1, -1))
      out.push(
        onCite ? (
          <button key={k++} type="button" onClick={() => onCite(n)} className="mx-0.5 rounded bg-accent/10 px-1 align-super text-[10px] font-medium text-accent hover:bg-accent/20" aria-label={`Source ${n}`}>
            {n}
          </button>
        ) : (
          t
        ),
      )
    }
    last = m.index + t.length
  }
  if (last < s.length) out.push(s.slice(last))
  return out
}
