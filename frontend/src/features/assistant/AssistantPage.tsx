import { ArrowUp, FileText, Lock, MessageCircleHeart, MessageSquarePlus, ShieldCheck, Square, Trash2, Cloud } from 'lucide-react'
import { motion } from 'motion/react'
import { Nova } from '../../components/nova/Nova'
import { useNova } from '../../components/nova/nova-context'
import { interestPrompts, useOnboarding } from '../onboarding/prefs'
import { useEffect, useMemo, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { Link } from 'react-router'
import clsx from 'clsx'
import { Badge, Button, Card, EmptyState, ErrorState, IconButton, InlineAlert, LoadingCard, PageHeader, Textarea } from '../../components/ui/primitives'
import { api, errorMessage, postStream } from '../../lib/api'
import type { AiStatus, ChatMessageView, ConversationThread, ConversationView, DataClass, Page } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { provenance } from './providers'
import { RichText } from './RichText'

const SUGGESTIONS = [
  { text: 'How should I plan a focused study week?', hint: 'General question: may use free cloud AI' },
  { text: 'When is my electricity bill due?', hint: 'Uses your documents: stays on this device' },
  { text: 'Remember that I prefer meetings after 11 am', hint: 'Saves to My Memory' },
]

interface Pending {
  user: ChatMessageView
  text: string
  dataClass?: DataClass
  reason?: string
}

export function AssistantPage() {
  const conversations = useApi<Page<ConversationView>>('/assistant/conversations?size=50')
  const status = useApi<AiStatus>('/assistant/status')
  const [activeId, setActiveId] = useState<string | null>(null)
  const thread = useApi<ConversationThread>(activeId ? `/assistant/conversations/${activeId}` : null)
  const [messages, setMessages] = useState<ChatMessageView[]>([])
  const [threadClass, setThreadClass] = useState<DataClass | null>(null)
  const [pending, setPendingState] = useState<Pending | null>(null)
  // Mirror of `pending` for event handlers; state updaters must stay pure (React may call them twice).
  const pendingRef = useRef<Pending | null>(null)
  const setPending = (next: Pending | null | ((p: Pending | null) => Pending | null)) => {
    pendingRef.current = typeof next === 'function' ? next(pendingRef.current) : next
    setPendingState(pendingRef.current)
  }
  const [draft, setDraft] = useState('')
  const [privateMode, setPrivateMode] = useState(false)
  const [error, setError] = useState<string>()
  const abort = useRef<AbortController | null>(null)
  const endRef = useRef<HTMLDivElement>(null)
  const inputRef = useRef<HTMLTextAreaElement>(null)
  const { busy, flash } = useNova()
  const { prefs } = useOnboarding()
  // The first suggestion follows the person's interests (picked in onboarding or Settings), if any.
  const suggestions = useMemo(() => {
    const picked = prefs.interests.map((i) => interestPrompts[i]).filter(Boolean)
    if (!picked.length) return SUGGESTIONS
    return [{ text: picked[0], hint: 'Based on your interests: may use free cloud AI' }, ...SUGGESTIONS.slice(1)]
  }, [prefs.interests])
  // Nova thinks only while a reply is really on its way.
  const answering = pending !== null
  useEffect(() => (answering ? busy('thinking', 'Thinking about your question…') : undefined), [answering, busy])

  // Load a selected conversation into the local message list.
  const loadedId = thread.data?.conversation.id
  const [syncedId, setSyncedId] = useState<string | null>(null)
  if (loadedId && loadedId !== syncedId && loadedId === activeId) {
    setSyncedId(loadedId)
    setMessages(thread.data!.messages)
    setThreadClass(thread.data!.conversation.dataClass)
  }

  useEffect(() => {
    endRef.current?.scrollIntoView?.({ block: 'end' })
  }, [messages, pending?.text])

  useEffect(() => () => abort.current?.abort(), [])

  function newChat() {
    abort.current?.abort()
    setActiveId(null)
    setSyncedId(null)
    setMessages([])
    setThreadClass(null)
    setPending(null)
    setError(undefined)
    setPrivateMode(false)
    inputRef.current?.focus()
  }

  function open(id: string) {
    if (id === activeId) return
    abort.current?.abort()
    setPending(null)
    setError(undefined)
    setActiveId(id)
  }

  async function remove(c: ConversationView) {
    if (!window.confirm(`Delete "${c.title}"? This can't be undone.`)) return
    try {
      await api.delete(`/assistant/conversations/${c.id}`)
      if (c.id === activeId) newChat()
      conversations.reload()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function send(text: string) {
    const content = text.trim()
    if (!content || pending) return
    setError(undefined)
    setDraft('')
    const ctrl = new AbortController()
    abort.current = ctrl
    const optimistic: ChatMessageView = { id: `tmp-${Date.now()}`, role: 'USER', content, dataClass: null, provider: null, model: null, sources: [], createdAt: new Date().toISOString() }
    setPending({ user: optimistic, text: '' })
    let conversationId = activeId
    try {
      await postStream(
        '/assistant/messages',
        { conversationId: activeId, content, privateMode },
        (name, data) => {
          if (name === 'start') {
            const d = data as { conversationId: string; userMessage: ChatMessageView; dataClass: DataClass; reason: string }
            conversationId = d.conversationId
            setThreadClass(d.dataClass)
            setPending((p) => (p ? { ...p, user: d.userMessage, dataClass: d.dataClass, reason: d.reason } : p))
          } else if (name === 'text') {
            const t = (data as { t: string }).t
            setPending((p) => (p ? { ...p, text: p.text + t } : p))
          } else if (name === 'done') {
            const reply = data as ChatMessageView
            const p = pendingRef.current
            setPending(null)
            if (p) setMessages((m) => [...m, p.user, reply])
          } else if (name === 'error') {
            setError((data as { message: string }).message)
            flash('error', 'Oops, I couldn’t answer that one. Let’s try again.')
            const p = pendingRef.current
            setPending(null)
            if (p) setMessages((m) => [...m, p.user])
          }
        },
        ctrl.signal,
      )
    } catch (e) {
      if (!(e instanceof DOMException && e.name === 'AbortError')) {
        setError(errorMessage(e))
        flash('error', 'Oops, something went wrong. Let’s try again.')
      }
      const p = pendingRef.current
      setPending(null)
      if (p && p.user.id.startsWith('tmp-')) setDraft(content) // never lose what was typed
      else if (p) setMessages((m) => [...m, p.user])
    } finally {
      abort.current = null
      if (conversationId && conversationId !== activeId) {
        setSyncedId(conversationId)
        setActiveId(conversationId)
      }
      conversations.reload()
    }
  }

  function stop() {
    abort.current?.abort()
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    void send(draft)
  }

  function onKey(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault()
      void send(draft)
    }
  }

  const s = status.data
  const localProblem = s && (!s.local.reachable ? 'NOVA’s on-device AI isn’t running, so private questions can’t be answered right now. Start Ollama on this computer, then refresh.' : !s.local.chatModelInstalled ? `The on-device model ${s.local.chatModel} isn’t installed.` : null)
  const anyCloud = s?.cloud.some((c) => c.configured)
  const list = conversations.data?.items ?? []
  const showEmpty = messages.length === 0 && !pending && !(activeId && thread.loading)

  return (
    <div className="mx-auto flex h-[calc(100dvh-9rem)] max-w-[1200px] flex-col px-4 py-5 sm:px-6 lg:h-[calc(100dvh-4rem)] lg:px-8">
      <PageHeader title="Chat with NOVA" icon={MessageCircleHeart} tint="pink" description="Your personal AI companion. Private questions stay on this device; general ones may use free cloud AI, with nothing personal attached."
        actions={<Button icon={MessageSquarePlus} onClick={newChat}>New chat</Button>} />

      <div className="mt-5 grid min-h-0 flex-1 gap-4 lg:grid-cols-[260px_1fr]">
        <Card className="hidden min-h-0 flex-col overflow-hidden lg:flex">
          <h2 className="border-b border-border px-4 py-3 font-display text-sm font-extrabold text-fg">Your chats</h2>
          <nav aria-label="Conversations" className="min-h-0 flex-1 overflow-y-auto p-1.5">
            {conversations.loading && !conversations.data ? (
              <p className="px-2 py-3 text-xs text-fg-subtle">Loading…</p>
            ) : list.length === 0 ? (
              <p className="px-2 py-3 text-xs text-fg-subtle">No conversations yet.</p>
            ) : (
              <ul className="space-y-0.5">
                {list.map((c) => (
                  <li key={c.id} className="group flex items-center gap-1">
                    <button type="button" onClick={() => open(c.id)} aria-current={c.id === activeId ? 'page' : undefined}
                      className={clsx('flex min-w-0 flex-1 items-center gap-2 rounded-xl px-2.5 py-2 text-left text-sm', c.id === activeId ? 'bg-pink/60 font-semibold text-fg' : 'text-fg-muted hover:bg-surface-2')}>
                      {c.dataClass === 'PERSONAL' ? <Lock className="size-3 shrink-0 text-success" aria-label="Private" /> : <Cloud className="size-3 shrink-0 text-fg-subtle" aria-label="General" />}
                      <span className="truncate">{c.title}</span>
                    </button>
                    <IconButton icon={Trash2} label={`Delete ${c.title}`} onClick={() => remove(c)} className="opacity-0 focus:opacity-100 group-hover:opacity-100" />
                  </li>
                ))}
              </ul>
            )}
          </nav>
        </Card>

        <Card className="flex min-h-0 flex-col overflow-hidden">
          {threadClass && (
            <div className={clsx('flex items-center gap-2 border-b border-border px-4 py-2 text-xs', threadClass === 'PERSONAL' ? 'text-success' : 'text-fg-subtle')}>
              {threadClass === 'PERSONAL' ? <ShieldCheck className="size-3.5" aria-hidden /> : <Cloud className="size-3.5" aria-hidden />}
              {threadClass === 'PERSONAL' ? 'Private conversation: answered only on this device, using your documents and memory.' : 'General conversation: no personal data is attached, so free cloud AI may answer.'}
            </div>
          )}
          <div className="min-h-0 flex-1 overflow-y-auto px-4 py-4">
            {localProblem && <div className="mb-3"><InlineAlert tone="warning">{localProblem}</InlineAlert></div>}
            {activeId && thread.error ? (
              <ErrorState description={errorMessage(thread.error)} onRetry={thread.reload} />
            ) : activeId && thread.loading && messages.length === 0 ? (
              <LoadingCard rows={4} />
            ) : showEmpty ? (
              <div className="flex h-full flex-col items-center justify-center">
                <EmptyState
                  icon={MessageCircleHeart}
                  tint="pink"
                  art={<Nova mood="happy" size={104} decorative />}
                  title="Hey! What can I help with?"
                  description={anyCloud ? 'Questions about your documents, money, tasks or memory stay on this device.' : 'Every answer is produced on this device. Add free API keys to .env to use cloud AI for general questions.'}
                />
                <ul className="mt-2 grid w-full max-w-2xl gap-2 sm:grid-cols-3">
                  {suggestions.map((sg) => (
                    <li key={sg.text}>
                      <button type="button" onClick={() => void send(sg.text)} className="h-full w-full rounded-2xl bg-pink/45 p-3.5 text-left text-sm font-semibold text-fg transition-transform hover:-translate-y-0.5 hover:bg-pink/70 dark:bg-pink/25">
                        {sg.text}
                        <span className="mt-1 block text-xs font-normal text-fg-subtle">{sg.hint}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              </div>
            ) : (
              <ol className="space-y-5" aria-label="Messages">
                {messages.map((m) => <Message key={m.id} m={m} />)}
                {pending && (
                  <>
                    <Message m={pending.user} />
                    <li className="flex gap-3" aria-busy="true">
                      <AssistantAvatar thinking />
                      <div className="min-w-0 flex-1 text-sm leading-relaxed text-fg">
                        {pending.text ? <RichText text={pending.text} /> : (
                          <div className="flex items-center gap-2 pt-1.5">
                            <TypingDots />
                            <p className="text-sm text-fg-subtle">{pending.dataClass === 'PERSONAL' ? 'Thinking on this device… this can take a little while.' : 'Thinking…'}</p>
                          </div>
                        )}
                      </div>
                    </li>
                  </>
                )}
              </ol>
            )}
            <div ref={endRef} />
          </div>

          <form onSubmit={onSubmit} className="border-t border-border bg-surface-2/40 p-3">
            {error && <div className="mb-2"><InlineAlert>{error}</InlineAlert></div>}
            <div role="status" aria-live="polite" className="sr-only">{pending ? 'NOVA is answering' : ''}</div>
            <div className="flex items-end gap-2">
              <Textarea ref={inputRef} aria-label="Message NOVA" placeholder="Ask anything…" rows={2} maxLength={4000} value={draft}
                onChange={(e) => setDraft(e.target.value)} onKeyDown={onKey} className="max-h-40 min-h-[48px] resize-none rounded-2xl" />
              {pending ? (
                <Button icon={Square} onClick={stop} aria-label="Stop answering">Stop</Button>
              ) : (
                <Button type="submit" variant="primary" icon={ArrowUp} disabled={!draft.trim()}>Send</Button>
              )}
            </div>
            <div className="mt-2 flex flex-wrap items-center justify-between gap-2 text-2xs text-fg-subtle">
              {threadClass === 'PERSONAL' || s?.localOnly ? (
                <span className="flex items-center gap-1"><Lock className="size-3" aria-hidden />{s?.localOnly ? 'Local-only is on in Settings: every answer stays on this device.' : 'This conversation stays on this device.'}</span>
              ) : (
                <label className="flex cursor-pointer items-center gap-1.5">
                  <input type="checkbox" checked={privateMode} onChange={(e) => setPrivateMode(e.target.checked)} className="accent-[var(--color-accent)]" />
                  Keep this conversation on this device
                </label>
              )}
              <span>Enter to send · Shift+Enter for a new line</span>
            </div>
          </form>
        </Card>
      </div>
    </div>
  )
}

function AssistantAvatar({ thinking = false }: { thinking?: boolean }) {
  return (
    <span className="flex size-9 shrink-0 items-center justify-center rounded-full bg-pink/60 dark:bg-pink/30">
      <Nova mood={thinking ? 'thinking' : 'happy'} size={30} decorative />
    </span>
  )
}

/** Typing indicator: three soft dots. Reduced motion shows them still. */
function TypingDots() {
  return (
    <span className="flex gap-1" aria-hidden>
      {[0, 1, 2].map((i) => (
        <motion.span key={i} className="size-2 rounded-full bg-pink-ink/60" animate={{ y: [0, -4, 0], opacity: [0.5, 1, 0.5] }} transition={{ duration: 0.9, repeat: Infinity, delay: i * 0.15 }} />
      ))}
    </span>
  )
}

function Message({ m }: { m: ChatMessageView }) {
  const [openSource, setOpenSource] = useState<number | null>(null)
  if (m.role === 'USER') {
    return (
      <li className="flex justify-end">
        <div className="max-w-[85%] whitespace-pre-wrap rounded-2xl rounded-br-md bg-accent px-4 py-2.5 text-sm text-accent-fg">{m.content}</div>
      </li>
    )
  }
  const p = provenance(m)
  return (
    <li className="flex gap-3">
      <AssistantAvatar />
      <div className="min-w-0 flex-1">
        <div className="text-sm leading-relaxed text-fg">
          <RichText text={m.content} onCite={m.sources.length ? (n) => setOpenSource(n) : undefined} />
        </div>
        {m.sources.length > 0 && (
          <div className="mt-2">
            <p className="text-2xs font-medium text-fg-subtle">Sources from your documents</p>
            <ol className="mt-1 space-y-1">
              {m.sources.map((src, i) => (
                <li key={`${src.documentId}-${src.chunk}`} className={clsx('rounded-md border px-2 py-1.5 text-2xs', openSource === i + 1 ? 'border-accent bg-accent/5' : 'border-border')}>
                  <Link to={`/documents?q=${encodeURIComponent(src.filename)}`} className="flex items-center gap-1 font-medium text-fg hover:text-accent">
                    <span className="text-fg-subtle">[{i + 1}]</span><FileText className="size-3" aria-hidden />{src.filename}
                  </Link>
                  <p className="mt-0.5 line-clamp-2 text-fg-subtle">{src.excerpt}</p>
                </li>
              ))}
            </ol>
          </div>
        )}
        <p className="mt-1.5 flex items-center gap-1.5 text-2xs text-fg-subtle" title={p.detail}>
          <Badge tone={p.local ? 'success' : 'neutral'}>{p.local ? <Lock className="mr-1 inline size-2.5" aria-hidden /> : null}{p.label}</Badge>
          <span className="truncate">{p.detail}</span>
        </p>
      </div>
    </li>
  )
}
