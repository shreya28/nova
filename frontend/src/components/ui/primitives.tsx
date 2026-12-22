import clsx from 'clsx'
import { initialsOf } from '../../lib/format'
import { AlertTriangle, type LucideIcon } from 'lucide-react'
import type { ButtonHTMLAttributes, HTMLAttributes, InputHTMLAttributes, ReactNode, Ref, SelectHTMLAttributes, TextareaHTMLAttributes } from 'react'

/* ---------- Button ---------- */
type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger'
type ButtonSize = 'sm' | 'md'

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant
  size?: ButtonSize
  icon?: LucideIcon
}

const buttonVariants: Record<ButtonVariant, string> = {
  primary: 'bg-accent text-accent-fg hover:bg-accent-hover shadow-card',
  secondary: 'bg-surface text-fg border border-border hover:bg-surface-hover shadow-card',
  ghost: 'text-fg-muted hover:text-fg hover:bg-surface-hover',
  danger: 'bg-danger text-white hover:opacity-90',
}

export function Button({ variant = 'secondary', size = 'md', icon: Icon, className, children, type = 'button', ...rest }: ButtonProps) {
  return (
    <button
      type={type}
      className={clsx(
        'inline-flex items-center justify-center gap-1.5 rounded-lg font-medium transition-colors disabled:opacity-50 disabled:pointer-events-none whitespace-nowrap',
        size === 'sm' ? 'h-7 px-2.5 text-xs' : 'h-8 px-3 text-sm',
        buttonVariants[variant],
        className,
      )}
      {...rest}
    >
      {Icon && <Icon className={size === 'sm' ? 'size-3.5' : 'size-4'} aria-hidden />}
      {children}
    </button>
  )
}

export function IconButton({ icon: Icon, label, className, ...rest }: ButtonHTMLAttributes<HTMLButtonElement> & { icon: LucideIcon; label: string }) {
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      className={clsx('inline-flex size-8 items-center justify-center rounded-lg text-fg-muted transition-colors hover:bg-surface-hover hover:text-fg', className)}
      {...rest}
    >
      <Icon className="size-4" aria-hidden />
    </button>
  )
}

/* ---------- Card ---------- */
export function Card({ className, children, ...rest }: HTMLAttributes<HTMLElement>) {
  return (
    <section className={clsx('rounded-card border border-border bg-surface shadow-card', className)} {...rest}>
      {children}
    </section>
  )
}

export function CardHeader({ title, description, action, icon: Icon }: { title: string; description?: string; action?: ReactNode; icon?: LucideIcon }) {
  return (
    <header className="flex items-start justify-between gap-3 px-5 pt-4 pb-3">
      <div className="min-w-0">
        <h2 className="flex items-center gap-2 text-[13px] font-semibold tracking-tight text-fg">
          {Icon && <Icon className="size-4 text-fg-subtle" aria-hidden />}
          {title}
        </h2>
        {description && <p className="mt-0.5 text-xs text-fg-subtle">{description}</p>}
      </div>
      {action}
    </header>
  )
}

/* ---------- Badge ---------- */
type Tone = 'neutral' | 'accent' | 'success' | 'warning' | 'danger'
const toneClasses: Record<Tone, string> = {
  neutral: 'bg-surface-2 text-fg-muted',
  accent: 'bg-accent-soft text-accent',
  success: 'bg-success-soft text-success',
  warning: 'bg-warning-soft text-warning',
  danger: 'bg-danger-soft text-danger',
}

export function Badge({ tone = 'neutral', children, className }: { tone?: Tone; children: ReactNode; className?: string }) {
  return <span className={clsx('inline-flex items-center gap-1 whitespace-nowrap rounded-md px-1.5 py-0.5 text-2xs font-medium', toneClasses[tone], className)}>{children}</span>
}

export function Dot({ tone = 'neutral' }: { tone?: Tone }) {
  const c: Record<Tone, string> = { neutral: 'bg-fg-subtle', accent: 'bg-accent', success: 'bg-success', warning: 'bg-warning', danger: 'bg-danger' }
  return <span aria-hidden className={clsx('inline-block size-1.5 shrink-0 rounded-full', c[tone])} />
}

/* ---------- Kbd ---------- */
export function Kbd({ children }: { children: ReactNode }) {
  return <kbd className="rounded border border-border bg-surface-2 px-1.5 py-px font-mono text-2xs text-fg-subtle">{children}</kbd>
}

/* ---------- Progress ---------- */
export function Progress({ value, tone = 'accent', label }: { value: number; tone?: Tone; label: string }) {
  const pct = Math.max(0, Math.min(100, value))
  const bar: Record<Tone, string> = { neutral: 'bg-fg-subtle', accent: 'bg-accent', success: 'bg-success', warning: 'bg-warning', danger: 'bg-danger' }
  return (
    <div role="progressbar" aria-label={label} aria-valuenow={Math.round(pct)} aria-valuemin={0} aria-valuemax={100} className="h-1.5 w-full overflow-hidden rounded-full bg-surface-2">
      <div className={clsx('h-full rounded-full transition-[width] duration-500', bar[tone])} style={{ width: `${pct}%` }} />
    </div>
  )
}

/* ---------- Avatar ---------- */
export function Avatar({ name, size = 'md' }: { name: string; size?: 'sm' | 'md' }) {
  const initials = initialsOf(name)
  return (
    <span aria-hidden className={clsx('inline-flex shrink-0 items-center justify-center rounded-full bg-accent-soft font-semibold text-accent', size === 'sm' ? 'size-6 text-2xs' : 'size-8 text-xs')}>
      {initials}
    </span>
  )
}

/* ---------- States ---------- */
export function Skeleton({ className }: { className?: string }) {
  return <div aria-hidden className={clsx('animate-pulse rounded-md bg-surface-2', className)} />
}

export function LoadingCard({ rows = 3 }: { rows?: number }) {
  return (
    <Card className="p-5" aria-busy="true" aria-label="Loading">
      <Skeleton className="h-4 w-32" />
      <div className="mt-5 space-y-3">
        {Array.from({ length: rows }, (_, i) => (
          <Skeleton key={i} className="h-3.5" />
        ))}
      </div>
    </Card>
  )
}

export function EmptyState({ icon: Icon, title, description, action }: { icon: LucideIcon; title: string; description: string; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center justify-center px-6 py-12 text-center">
      <div className="mb-4 flex size-10 items-center justify-center rounded-xl border border-border bg-surface-2">
        <Icon className="size-5 text-fg-subtle" aria-hidden />
      </div>
      <h2 className="text-sm font-semibold text-fg">{title}</h2>
      <p className="mt-1 max-w-sm text-sm text-fg-subtle">{description}</p>
      {action && <div className="mt-5">{action}</div>}
    </div>
  )
}

export function ErrorState({ title = 'Something went wrong', description, onRetry }: { title?: string; description: string; onRetry?: () => void }) {
  return (
    <div role="alert" className="flex flex-col items-center justify-center px-6 py-12 text-center">
      <div className="mb-4 flex size-10 items-center justify-center rounded-xl bg-danger-soft">
        <AlertTriangle className="size-5 text-danger" aria-hidden />
      </div>
      <h2 className="text-sm font-semibold text-fg">{title}</h2>
      <p className="mt-1 max-w-sm text-sm text-fg-subtle">{description}</p>
      {onRetry && (
        <Button className="mt-5" onClick={onRetry}>
          Try again
        </Button>
      )}
    </div>
  )
}

/* ---------- Forms ---------- */
/** Controls fill their container unless the caller sets a width (avoids w-full vs w-* fights decided by CSS order). */
const control = (className?: string) => clsx(controlClass, !/(^|\s)w-/.test(className ?? '') && 'w-full', className)
const controlClass =
  'h-9 rounded-lg border border-border bg-surface px-3 text-[13px] text-fg shadow-card placeholder:text-fg-subtle transition-colors hover:border-border-strong focus:border-accent focus:outline-none focus:ring-2 focus:ring-accent/25 disabled:opacity-60 aria-[invalid=true]:border-danger'

export function Field({ label, htmlFor, error, hint, children, className }: { label: string; htmlFor: string; error?: string; hint?: string; children: ReactNode; className?: string }) {
  return (
    <div className={clsx('min-w-0', className)}>
      <label htmlFor={htmlFor} className="mb-1 block text-xs font-medium text-fg-muted">
        {label}
      </label>
      {children}
      {error ? (
        <p id={`${htmlFor}-error`} className="mt-1 text-2xs text-danger">
          {error}
        </p>
      ) : hint ? (
        <p id={`${htmlFor}-hint`} className="mt-1 text-2xs text-fg-subtle">
          {hint}
        </p>
      ) : null}
    </div>
  )
}

export function Input({ className, invalid, ...rest }: InputHTMLAttributes<HTMLInputElement> & { invalid?: boolean }) {
  return <input aria-invalid={invalid || undefined} aria-describedby={invalid && rest.id ? `${rest.id}-error` : undefined} className={control(className)} {...rest} />
}

export function Select({ className, children, ...rest }: SelectHTMLAttributes<HTMLSelectElement>) {
  return (
    <select className={clsx(control(className), 'pr-8')} {...rest}>
      {children}
    </select>
  )
}

export function Textarea({ className, ...rest }: TextareaHTMLAttributes<HTMLTextAreaElement> & { ref?: Ref<HTMLTextAreaElement> }) {
  return <textarea className={clsx(control(className), 'h-auto py-2', !/(^|\s)min-h-/.test(className ?? '') && 'min-h-20')} {...rest} />
}

/** Page heading row shared by module pages. */
export function PageHeader({ title, description, icon: Icon, actions }: { title: string; description?: string; icon?: LucideIcon; actions?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div className="flex items-center gap-3">
        {Icon && (
          <span className="flex size-9 items-center justify-center rounded-lg border border-border bg-surface shadow-card">
            <Icon className="size-[18px] text-fg-muted" aria-hidden />
          </span>
        )}
        <div>
          <h1 className="text-xl font-semibold tracking-tight">{title}</h1>
          {description && <p className="text-[13px] text-fg-subtle">{description}</p>}
        </div>
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}

export function InlineAlert({ tone = 'danger', children }: { tone?: 'danger' | 'success' | 'warning' | 'accent'; children: ReactNode }) {
  const c = { danger: 'border-danger/30 bg-danger-soft text-danger', success: 'border-success/30 bg-success-soft text-success', warning: 'border-warning/30 bg-warning-soft text-warning', accent: 'border-accent/30 bg-accent-soft text-accent' }
  return (
    <div role={tone === 'danger' ? 'alert' : 'status'} className={clsx('rounded-lg border px-3 py-2 text-xs', c[tone])}>
      {children}
    </div>
  )
}
