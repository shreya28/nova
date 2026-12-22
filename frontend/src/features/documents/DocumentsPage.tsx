import clsx from 'clsx'
import { Download, Eye, FileHeart, FileImage, FileText, Search, Trash2, X } from 'lucide-react'
import { useEffect, useRef, useState, type DragEvent, type ReactNode } from 'react'
import { Nova } from '../../components/nova/Nova'
import { useNova } from '../../components/nova/nova-context'
import { useSession } from '../../app/session'
import { Badge, Button, Card, EmptyState, ErrorState, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Select } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatBytes, formatDate } from '../../lib/format'
import type { NovaDocument, Page } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { PipelinePanel } from './PipelinePanel'

const TYPES = ['BILL', 'INVOICE', 'RECEIPT', 'BANK_STATEMENT', 'CONTRACT', 'MEDICAL', 'OTHER'] as const
const typeLabel = (t: string | null) => (t ? t.charAt(0) + t.slice(1).toLowerCase().replace('_', ' ') : 'Unclassified')
const statusInfo: Record<NovaDocument['status'], { label: string; tone: 'success' | 'warning' | 'danger' | 'neutral' }> = {
  PROCESSED: { label: 'Read and filed', tone: 'success' },
  NEEDS_OCR: { label: 'Saved, can’t read images yet', tone: 'warning' },
  FAILED: { label: 'Couldn’t read this one', tone: 'danger' },
  UPLOADED: { label: 'Uploaded', tone: 'neutral' },
}

interface SearchHit {
  document: NovaDocument
  snippet: string
}

/** Renders «highlighted» spans from the server's ts_headline output as <mark>, without injecting HTML. */
function Snippet({ text }: { text: string }) {
  const parts: ReactNode[] = []
  text.split('«').forEach((chunk, i) => {
    if (i === 0) return parts.push(chunk)
    const [hit, rest = ''] = chunk.split('»')
    parts.push(
      <mark key={i} className="rounded bg-warning-soft px-0.5 text-fg">
        {hit}
      </mark>,
      rest,
    )
  })
  return <p className="mt-1 line-clamp-2 text-xs text-fg-muted">{parts}</p>
}

export function DocumentsPage() {
  const { user } = useSession()
  const [type, setType] = useState('')
  const [query, setQuery] = useState('')
  const [submitted, setSubmitted] = useState('')
  const list = useApi<Page<NovaDocument>>(`/documents?size=200${type ? `&type=${type}` : ''}`)
  const hits = useApi<SearchHit[]>(submitted ? `/documents/search?q=${encodeURIComponent(submitted)}` : null)
  const [uploading, setUploading] = useState<string[]>([])
  const { busy } = useNova()
  // Nova shows as working only while files are really being uploaded and read.
  useEffect(() => (uploading.length ? busy('working', 'Reading your document…') : undefined), [uploading.length, busy])
  const [messages, setMessages] = useState<{ tone: 'success' | 'warning' | 'danger'; text: string }[]>([])
  const [dragging, setDragging] = useState(false)
  const [preview, setPreview] = useState<{ doc: NovaDocument; text: string } | null>(null)
  const [uploads, setUploads] = useState(0)
  const fileRef = useRef<HTMLInputElement>(null)

  async function upload(files: FileList | File[]) {
    const arr = Array.from(files).slice(0, 10)
    setMessages([])
    setUploading(arr.map((f) => f.name))
    const out: typeof messages = []
    for (const f of arr) {
      try {
        const r = await api.upload<{ document: NovaDocument; duplicate: boolean }>('/documents', f)
        out.push(
          r.duplicate
            ? { tone: 'warning', text: `${f.name}: already uploaded as “${r.document.filename}”.` }
            : { tone: 'success', text: `${f.name}: uploaded${r.document.documentType && r.document.documentType !== 'OTHER' ? ` · looks like a ${typeLabel(r.document.documentType).toLowerCase()}` : ''}.` },
        )
      } catch (e) {
        out.push({ tone: 'danger', text: `${f.name}: ${errorMessage(e)}` })
      }
    }
    setMessages(out)
    setUploading([])
    setUploads((n) => n + 1)
    if (fileRef.current) fileRef.current.value = ''
    list.reload()
  }

  function onDrop(e: DragEvent) {
    e.preventDefault()
    setDragging(false)
    if (e.dataTransfer.files.length) upload(e.dataTransfer.files)
  }

  async function remove(d: NovaDocument) {
    if (!window.confirm(`Delete "${d.filename}"? The file and its extracted text are removed permanently.`)) return
    try {
      await api.delete(`/documents/${d.id}`)
      list.setData((p) => p && { ...p, items: p.items.filter((x) => x.id !== d.id), totalItems: p.totalItems - 1 })
      hits.setData((p) => p?.filter((h) => h.document.id !== d.id))
      if (preview?.doc.id === d.id) setPreview(null)
    } catch (e) {
      setMessages([{ tone: 'danger', text: errorMessage(e) }])
    }
  }

  async function changeType(d: NovaDocument, documentType: string) {
    try {
      const u = await api.patch<NovaDocument>(`/documents/${d.id}`, { documentType })
      list.setData((p) => p && { ...p, items: p.items.map((x) => (x.id === u.id ? u : x)) })
      setUploads((n) => n + 1)
    } catch (e) {
      setMessages([{ tone: 'danger', text: errorMessage(e) }])
    }
  }

  async function showText(d: NovaDocument) {
    try {
      setPreview({ doc: d, text: (await api.get<{ text: string }>(`/documents/${d.id}/text`)).text })
    } catch (e) {
      setMessages([{ tone: 'danger', text: errorMessage(e) }])
    }
  }

  async function download(d: NovaDocument) {
    try {
      await api.download(`/documents/${d.id}/content`, d.filename)
    } catch (e) {
      setMessages([{ tone: 'danger', text: errorMessage(e) }])
    }
  }

  const rows: { doc: NovaDocument; snippet?: string }[] = submitted ? (hits.data ?? []).map((h) => ({ doc: h.document, snippet: h.snippet })) : (list.data?.items ?? []).map((doc) => ({ doc }))
  const state = submitted ? hits : list

  return (
    <div className="mx-auto max-w-[1080px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="My Documents" icon={FileHeart} tint="peach" description="All your important stuff, organised. Files stay on your own NOVA server." />

      <div
        onDragOver={(e) => {
          e.preventDefault()
          setDragging(true)
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
        className={clsx('mt-5 flex flex-col items-center justify-center rounded-hero border-2 border-dashed px-6 py-8 text-center transition-colors', dragging ? 'scale-[1.01] border-peach-ink/50 bg-peach' : 'border-peach-ink/25 bg-peach/45 dark:bg-peach/20')}
      >
        <Nova mood={uploading.length ? 'working' : dragging ? 'excited' : 'happy'} size={72} decorative />
        <p className="mt-2 font-display text-base font-extrabold text-fg" aria-live="polite">
          {uploading.length ? `Reading your document${uploading.length > 1 ? 's' : ''}…` : dragging ? 'Ooh, drop it right here!' : 'Drop files here for NOVA to file away'}
        </p>
        {uploading.length > 0 && <p className="mt-0.5 text-xs text-fg-subtle">{uploading.join(', ')}</p>}
        <input ref={fileRef} id="doc-file" aria-label="Upload documents" type="file" multiple accept=".pdf,.png,.jpg,.jpeg,.txt,.csv" className="sr-only" onChange={(e) => e.target.files && upload(e.target.files)} />
        {!uploading.length && (
          <Button className="mt-3" variant="primary" onClick={() => fileRef.current?.click()}>
            Choose files
          </Button>
        )}
        <p className="mt-2 text-2xs text-fg-subtle">PDF, PNG, JPEG, text or CSV, up to 15 MB each. Photos and scans are kept safe, but NOVA can’t read the text in images yet.</p>
      </div>

      {messages.length > 0 && (
        <div className="mt-3 space-y-1.5">
          {messages.map((m, i) => (
            <InlineAlert key={i} tone={m.tone}>
              {m.text}
            </InlineAlert>
          ))}
        </div>
      )}

      <div className="mt-5 flex flex-wrap items-center gap-2">
        <form
          role="search"
          className="relative w-full sm:w-80"
          onSubmit={(e) => {
            e.preventDefault()
            setSubmitted(query.trim())
          }}
        >
          <Search className="pointer-events-none absolute top-3 left-3.5 size-4 text-fg-subtle" aria-hidden />
          <Input aria-label="Search document contents" placeholder="Search inside documents…" value={query} onChange={(e) => setQuery(e.target.value)} className="rounded-full pr-9 pl-10" />
          {submitted && (
            <button
              type="button"
              aria-label="Clear search"
              onClick={() => {
                setQuery('')
                setSubmitted('')
              }}
              className="absolute top-2.5 right-3 rounded-full p-0.5 text-fg-subtle hover:text-fg"
            >
              <X className="size-4" />
            </button>
          )}
        </form>
        {!submitted && (
          <Select aria-label="Filter by type" value={type} onChange={(e) => setType(e.target.value)} className="w-44">
            <option value="">All types</option>
            {TYPES.map((t) => (
              <option key={t} value={t}>
                {typeLabel(t)}
              </option>
            ))}
          </Select>
        )}
      </div>

      <div className="mt-3">
        {state.loading && !state.data ? (
          <LoadingCard rows={5} />
        ) : state.error ? (
          <Card>
            <ErrorState description={errorMessage(state.error)} onRetry={state.reload} />
          </Card>
        ) : rows.length === 0 ? (
          <Card>
            <EmptyState tint="peach" icon={FileText} title={submitted ? 'No matches' : 'No documents yet'} description={submitted ? 'Nothing in your documents matches that search.' : 'Upload a bill or receipt to get started.'} />
          </Card>
        ) : (
          <Card>
            <ul className="divide-y divide-border" aria-label={submitted ? 'Search results' : 'Documents'}>
              {rows.map(({ doc: d, snippet }) => {
                const Icon = d.mimeType.startsWith('image/') ? FileImage : FileText
                const st = statusInfo[d.status]
                return (
                  <li key={d.id} className="flex items-start gap-3 px-4 py-3">
                    <span className="mt-0.5 flex size-8 shrink-0 items-center justify-center rounded-lg bg-surface-2">
                      <Icon className="size-4 text-fg-subtle" aria-hidden />
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-xs font-medium text-fg">{d.filename}</p>
                      <div className="mt-1 flex flex-wrap items-center gap-1.5 text-2xs text-fg-subtle">
                        <Badge tone="accent">{typeLabel(d.documentType)}</Badge>
                        <Badge tone={st.tone}>{st.label}</Badge>
                        <span>
                          {formatBytes(d.sizeBytes)} · {formatDate(d.createdAt, user.timezone, { day: 'numeric', month: 'short', year: 'numeric' })}
                        </span>
                      </div>
                      {snippet && <Snippet text={snippet} />}
                    </div>
                    <div className="flex shrink-0 items-center gap-0.5">
                      <Select aria-label={`Type of ${d.filename}`} value={d.documentType ?? 'OTHER'} onChange={(e) => changeType(d, e.target.value)} className="hidden h-8 w-32 text-xs sm:block">
                        {TYPES.map((t) => (
                          <option key={t} value={t}>
                            {typeLabel(t)}
                          </option>
                        ))}
                      </Select>
                      {d.hasText && <IconButton icon={Eye} label={`Preview text of ${d.filename}`} onClick={() => showText(d)} />}
                      <IconButton icon={Download} label={`Download ${d.filename}`} onClick={() => download(d)} />
                      <IconButton icon={Trash2} label={`Delete ${d.filename}`} onClick={() => remove(d)} />
                    </div>
                  </li>
                )
              })}
            </ul>
          </Card>
        )}
      </div>

      <PipelinePanel refreshKey={uploads} />

      {preview && (
        <Card className="mt-5">
          <div className="flex items-center justify-between border-b border-border px-5 py-3">
            <h2 className="truncate text-xs font-semibold">Extracted text · {preview.doc.filename}</h2>
            <IconButton icon={X} label="Close preview" onClick={() => setPreview(null)} />
          </div>
          <pre className="max-h-96 overflow-auto px-5 py-4 font-mono text-xs leading-relaxed whitespace-pre-wrap text-fg-muted">{preview.text || 'No text was extracted.'}</pre>
        </Card>
      )}
    </div>
  )
}
