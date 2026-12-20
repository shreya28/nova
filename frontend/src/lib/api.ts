/**
 * API client. The access token lives only in memory (never localStorage); the refresh token is an HttpOnly cookie
 * the browser sends to /api/v1/auth automatically. A 401 triggers one silent refresh, shared by concurrent calls.
 */

export interface FieldError {
  field: string
  message: string
}

export class ApiError extends Error {
  readonly status: number
  readonly title: string
  readonly errors: FieldError[]

  constructor(status: number, title: string, detail: string, errors: FieldError[] = []) {
    super(detail || title)
    this.status = status
    this.title = title
    this.errors = errors
  }

  fieldError(field: string): string | undefined {
    return this.errors.find((e) => e.field === field)?.message
  }
}

let accessToken: string | null = null
let refreshing: Promise<boolean> | null = null
let onSessionExpired: (() => void) | null = null

export function setAccessToken(token: string | null) {
  accessToken = token
}

export function setSessionExpiredHandler(handler: (() => void) | null) {
  onSessionExpired = handler
}

const BASE = '/api/v1'

async function parseError(res: Response): Promise<ApiError> {
  let title = res.statusText || 'Request failed'
  let detail = ''
  let errors: FieldError[] = []
  try {
    const body = await res.json()
    title = body.title ?? title
    detail = body.detail ?? ''
    errors = Array.isArray(body.errors) ? body.errors : []
  } catch {
    /* non-JSON error body */
  }
  if (res.status >= 500 && !detail) detail = 'Something went wrong on our side. Please try again.'
  return new ApiError(res.status, title, detail, errors)
}

/** Exchanges the refresh cookie for a new access token. Returns false when there is no valid session. */
export async function refreshSession(): Promise<{ accessToken: string } | null> {
  const res = await fetch(`${BASE}/auth/refresh`, { method: 'POST', credentials: 'same-origin' })
  if (!res.ok) return null
  const body = await res.json()
  accessToken = body.accessToken
  return body
}

/** Refreshes the access token; concurrent callers share one request so a refresh token is never presented twice. */
export async function refreshOnce(): Promise<boolean> {
  refreshing ??= refreshSession()
    .then((r) => r !== null)
    .catch(() => false)
    .finally(() => {
      refreshing = null
    })
  return refreshing
}

export interface RequestOptions {
  method?: string
  body?: unknown
  headers?: Record<string, string>
  signal?: AbortSignal
  /** Internal: prevents refresh loops. */
  retried?: boolean
}

export async function request<T>(path: string, opts: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json', ...opts.headers }
  let body: BodyInit | undefined
  if (opts.body instanceof FormData) body = opts.body
  else if (opts.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(opts.body)
  }
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`

  const res = await fetch(`${BASE}${path}`, { method: opts.method ?? 'GET', headers, body, signal: opts.signal, credentials: 'same-origin' })

  if (res.status === 401 && !opts.retried && !path.startsWith('/auth/')) {
    if (await refreshOnce()) return request<T>(path, { ...opts, retried: true })
    accessToken = null
    onSessionExpired?.()
  }
  if (!res.ok) throw await parseError(res)
  if (res.status === 204) return undefined as T
  const type = res.headers.get('Content-Type') ?? ''
  return (type.includes('json') ? await res.json() : await res.text()) as T
}

export const api = {
  get: <T>(path: string, signal?: AbortSignal) => request<T>(path, { signal }),
  post: <T>(path: string, body?: unknown) => request<T>(path, { method: 'POST', body }),
  put: <T>(path: string, body?: unknown) => request<T>(path, { method: 'PUT', body }),
  patch: <T>(path: string, body?: unknown, headers?: Record<string, string>) => request<T>(path, { method: 'PATCH', body, headers }),
  delete: (path: string) => request<void>(path, { method: 'DELETE' }),
  upload: <T>(path: string, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return request<T>(path, { method: 'POST', body: form })
  },
  /** Downloads a protected file with the bearer token and hands it to the browser as a download. */
  async download(path: string, filename: string) {
    const headers: Record<string, string> = accessToken ? { Authorization: `Bearer ${accessToken}` } : {}
    let res = await fetch(`${BASE}${path}`, { headers })
    if (res.status === 401 && (await refreshOnce())) res = await fetch(`${BASE}${path}`, { headers: { Authorization: `Bearer ${accessToken}` } })
    if (!res.ok) throw await parseError(res)
    const url = URL.createObjectURL(await res.blob())
    const a = document.createElement('a')
    a.href = url
    a.download = filename
    a.click()
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
  },
}

/**
 * POSTs JSON and reads a server-sent-event stream, calling onEvent for each event. EventSource can't send the
 * Authorization header, so this uses fetch. Errors before the stream starts are thrown as ApiError.
 */
export async function postStream(path: string, body: unknown, onEvent: (name: string, data: unknown) => void, signal?: AbortSignal, retried = false): Promise<void> {
  const headers: Record<string, string> = { Accept: 'text/event-stream', 'Content-Type': 'application/json' }
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`
  const res = await fetch(`${BASE}${path}`, { method: 'POST', headers, body: JSON.stringify(body), signal, credentials: 'same-origin' })
  if (res.status === 401 && !retried) {
    if (await refreshOnce()) return postStream(path, body, onEvent, signal, true)
    accessToken = null
    onSessionExpired?.()
  }
  if (!res.ok) throw await parseError(res)
  if (!res.body) throw new ApiError(500, 'No response', 'The server sent an empty response.')
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  for (;;) {
    const { value, done } = await reader.read()
    if (value) buffer += value
    let sep: number
    while ((sep = buffer.search(/\r?\n\r?\n/)) >= 0) {
      const block = buffer.slice(0, sep)
      buffer = buffer.slice(buffer.slice(sep).match(/^\r?\n\r?\n/)![0].length + sep)
      let name = 'message'
      const data: string[] = []
      for (const line of block.split(/\r?\n/)) {
        if (line.startsWith('event:')) name = line.slice(6).trim()
        else if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''))
      }
      if (data.length) onEvent(name, JSON.parse(data.join('\n')))
    }
    if (done) break
  }
}

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) return e.message
  if (e instanceof TypeError) return "Can't reach NOVA's server. Check that the backend is running."
  return 'Something went wrong. Please try again.'
}
