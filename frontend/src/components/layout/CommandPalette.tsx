import clsx from 'clsx'
import { CornerDownLeft, Moon, Search, Sun } from 'lucide-react'
import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react'
import { useNavigate } from 'react-router'
import { allNavItems } from '../../app/navigation'
import { useTheme } from '../../theme/ThemeProvider'
import { Kbd } from '../ui/primitives'

interface Command {
  id: string
  label: string
  hint: string
  keywords?: string
  group: 'Go to' | 'Actions'
  icon: typeof Search
  run: () => void
}

export function CommandPalette({ onClose }: { onClose: () => void }) {
  const navigate = useNavigate()
  const { resolved, toggle } = useTheme()
  const [query, setQuery] = useState('')
  const [active, setActive] = useState(0)
  const inputRef = useRef<HTMLInputElement>(null)

  const commands = useMemo<Command[]>(
    () => [
      ...allNavItems.map((item) => ({
        id: `go-${item.path}`,
        label: item.label,
        hint: item.description,
        keywords: item.keywords ?? '',
        group: 'Go to' as const,
        icon: item.icon,
        run: () => navigate(item.path),
      })),
      {
        id: 'theme',
        label: resolved === 'dark' ? 'Switch to light theme' : 'Switch to dark theme',
        hint: 'Appearance',
        group: 'Actions',
        icon: resolved === 'dark' ? Sun : Moon,
        run: toggle,
      },
    ],
    [navigate, resolved, toggle],
  )

  const results = useMemo(() => {
    const q = query.trim().toLowerCase()
    if (!q) return commands
    return commands.filter((c) => [c.label, c.hint, c.keywords ?? ''].some((t) => t.toLowerCase().includes(q)))
  }, [commands, query])

  // The palette is mounted only while open, so state starts fresh each time.
  useEffect(() => {
    inputRef.current?.focus()
  }, [])

  const execute = (c: Command | undefined) => {
    if (!c) return
    onClose()
    c.run()
  }

  const onKeyDown = (e: KeyboardEvent) => {
    if (e.key === 'ArrowDown') {
      e.preventDefault()
      setActive((i) => Math.min(i + 1, results.length - 1))
    } else if (e.key === 'ArrowUp') {
      e.preventDefault()
      setActive((i) => Math.max(i - 1, 0))
    } else if (e.key === 'Enter') {
      e.preventDefault()
      execute(results[active])
    } else if (e.key === 'Escape') {
      onClose()
    }
  }

  let lastGroup = ''
  return (
    <div className="fixed inset-0 z-[60] flex items-start justify-center bg-black/25 px-4 pt-[12vh] backdrop-blur-[2px]" onMouseDown={onClose}>
      <div
        role="dialog"
        aria-modal="true"
        aria-label="Search and commands"
        className="w-full max-w-xl overflow-hidden rounded-2xl border border-border bg-surface shadow-pop"
        onMouseDown={(e) => e.stopPropagation()}
      >
        <div className="flex items-center gap-3 border-b border-border px-4">
          <Search className="size-4 text-fg-subtle" aria-hidden />
          <input
            ref={inputRef}
            value={query}
            onChange={(e) => {
              setQuery(e.target.value)
              setActive(0)
            }}
            onKeyDown={onKeyDown}
            placeholder="Search pages and actions…"
            aria-label="Search pages and actions"
            role="combobox"
            aria-expanded="true"
            aria-controls="nova-command-list"
            aria-activedescendant={results[active] ? `cmd-${results[active].id}` : undefined}
            className="h-12 flex-1 bg-transparent text-sm text-fg outline-none placeholder:text-fg-subtle"
          />
          <Kbd>Esc</Kbd>
        </div>
        <ul id="nova-command-list" role="listbox" aria-label="Results" className="max-h-[50vh] overflow-y-auto p-2">
          {results.length === 0 && <li className="px-3 py-8 text-center text-sm text-fg-subtle">No results for “{query}”.</li>}
          {results.map((c, i) => {
            const header = c.group !== lastGroup ? c.group : null
            lastGroup = c.group
            const Icon = c.icon
            return (
              <li key={c.id} role="presentation">
                {header && <div className="px-3 pt-2 pb-1 text-2xs font-medium uppercase tracking-wider text-fg-subtle">{header}</div>}
                <div
                  id={`cmd-${c.id}`}
                  role="option"
                  aria-selected={i === active}
                  onMouseEnter={() => setActive(i)}
                  onClick={() => execute(c)}
                  className={clsx('flex cursor-pointer items-center gap-3 rounded-lg px-3 py-2', i === active ? 'bg-surface-hover' : '')}
                >
                  <Icon className="size-4 text-fg-subtle" aria-hidden />
                  <span className="text-sm text-fg">{c.label}</span>
                  <span className="truncate text-xs text-fg-subtle">{c.hint}</span>
                  {i === active && <CornerDownLeft className="ml-auto size-3.5 shrink-0 text-fg-subtle" aria-hidden />}
                </div>
              </li>
            )
          })}
        </ul>
      </div>
    </div>
  )
}
