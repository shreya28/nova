import clsx from 'clsx'
export type { Tint } from './tints'
import { initialsOf } from '../../lib/format'
import { AlertTriangle, type LucideIcon } from 'lucide-react'
import { tintClasses, type Tint } from './tints'
import type { ButtonHTMLAttributes, HTMLAttributes, InputHTMLAttributes, ReactNode, Ref, SelectHTMLAttributes, TextareaHTMLAttributes } from 'react'

/** A rounded tile holding an icon in an area's colours. */
export function IconTile({ icon: Icon, tint = 'lavender', size = 'md', className }: { icon: LucideIcon; tint?: Tint; size?: 'sm' | 'md' | 'lg'; className?: string }) {
  const t = tintClasses[tint]
  const box = { sm: 'size-7 rounded-[10px]', md: 'size-9 rounded-xl', lg: 'size-12 rounded-2xl' }[size]
  const icon = { sm: 'size-3.5', md: 'size-[18px]', lg: 'size-6' }[size]
  return (
    <span aria-hidden className={clsx('inline-flex shrink-0 items-center justify-center', box, t.bg, t.ink, className)}>
      <Icon className={icon} strokeWidth={2.2} />
    </span>
  )
}

/* ---------- Button ---------- */
type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'soft'
type ButtonSize = 'sm' | 'md' | 'lg'

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant
  size?: ButtonSize
  icon?: LucideIcon
}

const buttonVariants: Record<ButtonVariant, string> = {
  primary: 'bg-accent text-accent-fg hover:bg-accent-hover shadow-float',
  secondary: 'bg-surface text-fg ring-1 ring-inset ring-border-strong hover:bg-surface-hover hover:ring-accent/30',
  soft: 'bg-accent-soft text-accent hover:bg-lavender',
  ghost: 'text-fg-muted hover:text-fg hover:bg-surface-hover',
  danger: 'bg-danger text-white hover:opacity-90',
}

export function Button({ variant = 'secondary', size = 'md', icon: Icon, className, children, type = 'button', ...rest }: ButtonProps) {
  return (
    <button
      type={type}
      className={clsx(
        'inline-flex items-center justify-center gap-1.5 rounded-full font-semibold whitespace-nowrap transition-[background-color,box-shadow,transform,color] duration-150 ease-[var(--ease-soft)] active:scale-[0.97] disabled:pointer-events-none disabled:opacity-50',
        { sm: 'h-8 px-3 text-xs', md: 'h-10 px-4 text-sm', lg: 'h-12 px-6 text-base' }[size],
        buttonVariants[variant],
        className,
      )}
      {...rest}
    >
      {Icon && <Icon className={size === 'sm' ? 'size-3.5' : 'size-4'} strokeWidth={2.3} aria-hidden />}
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
      className={clsx('inline-flex size-9 items-center justify-center rounded-full text-fg-subtle transition-[background-color,color,transform] duration-150 hover:bg-surface-hover hover:text-fg active:scale-95', className)}
      {...rest}
    >
      <Icon className="size-[18px]" aria-hidden />
    </button>
  )
}

/* ---------- Card ---------- */
/** A panel on the ivory page: white, hairline edge, generous radius. Pass `tint` for a pastel panel. */
export function Card({ className, children, tint, ...rest }: HTMLAttributes<HTMLElement> & { tint?: Tint }) {
  return (
    <section className={clsx('rounded-card', tint ? clsx(tintClasses[tint].bg, 'border border-transparent') : 'border border-border bg-surface', className)} {...rest}>
      {children}
    </section>
  )
}

export function CardHeader({ title, description, action, icon: Icon, tint }: { title: string; description?: string; action?: ReactNode; icon?: LucideIcon; tint?: Tint }) {
  return (
    <header className="flex items-start justify-between gap-3 px-5 pt-5 pb-3">
      <div className="flex min-w-0 items-start gap-3">
        {Icon && (tint ? <IconTile icon={Icon} tint={tint} size="sm" className="mt-0.5" /> : <Icon className="mt-1 size-4 shrink-0 text-fg-faint" aria-hidden />)}
        <div className="min-w-0">
          <h2 className="font-display text-base font-bold text-fg">{title}</h2>
          {description && <p className="mt-0.5 text-xs text-fg-subtle">{description}</p>}
        </div>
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
  return <span className={clsx('inline-flex items-center gap-1 whitespace-nowrap rounded-full px-2 py-0.5 text-2xs font-semibold', toneClasses[tone], className)}>{children}</span>
}

export function Dot({ tone = 'neutral' }: { tone?: Tone }) {
  const c: Record<Tone, string> = { neutral: 'bg-fg-faint', accent: 'bg-accent', success: 'bg-success', warning: 'bg-warning', danger: 'bg-danger' }
  return <span aria-hidden className={clsx('inline-block size-1.5 shrink-0 rounded-full', c[tone])} />
}

/* ---------- Kbd ---------- */
export function Kbd({ children }: { children: ReactNode }) {
  return <kbd className="rounded-md border border-border bg-surface-2 px-1.5 py-px font-sans text-2xs font-semibold text-fg-subtle">{children}</kbd>
}

/* ---------- Progress ---------- */
export function Progress({ value, tone = 'accent', label }: { value: number; tone?: Tone; label: string }) {
  const pct = Math.max(0, Math.min(100, value))
  const bar: Record<Tone, string> = { neutral: 'bg-fg-faint', accent: 'bg-accent', success: 'bg-success', warning: 'bg-warning', danger: 'bg-danger' }
  return (
    <div role="progressbar" aria-label={label} aria-valuenow={Math.round(pct)} aria-valuemin={0} aria-valuemax={100} className="h-2 w-full overflow-hidden rounded-full bg-surface-2">
      <div className={clsx('h-full rounded-full transition-[width] duration-700 ease-[var(--ease-soft)]', bar[tone])} style={{ width: `${pct}%` }} />
    </div>
  )
}

/* ---------- Avatar ---------- */
export function Avatar({ name, size = 'md' }: { name: string; size?: 'sm' | 'md' }) {
  const initials = initialsOf(name)
  return (
    <span aria-hidden className={clsx('inline-flex shrink-0 items-center justify-center rounded-full bg-pink font-display font-extrabold text-pink-ink', size === 'sm' ? 'size-7 text-2xs' : 'size-9 text-xs')}>
      {initials}
    </span>
  )
}

/* ---------- Tabs ---------- */
/** Pill tabs. Callers render the panels; this keeps the ARIA wiring in one place. */
export function Tabs<T extends string>({ value, onChange, items, label, className }: { value: T; onChange: (v: T) => void; items: { value: T; label: string; count?: number }[]; label: string; className?: string }) {
  return (
    <div role="tablist" aria-label={label} className={clsx('inline-flex max-w-full gap-1 overflow-x-auto rounded-full bg-surface-2 p-1', className)}>
      {items.map((it) => {
        const active = it.value === value
        return (
          <button
            key={it.value}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange(it.value)}
            className={clsx(
              'inline-flex h-8 shrink-0 items-center gap-1.5 rounded-full px-3.5 text-xs font-semibold transition-[background-color,color,box-shadow] duration-150',
              active ? 'bg-surface text-fg shadow-card ring-1 ring-border' : 'text-fg-subtle hover:text-fg',
            )}
          >
            {it.label}
            {it.count !== undefined && <span className={clsx('rounded-full px-1.5 text-2xs', active ? 'bg-accent-soft text-accent' : 'bg-surface text-fg-faint')}>{it.count}</span>}
          </button>
        )
      })}
    </div>
  )
}

/* ---------- States ---------- */
export function Skeleton({ className }: { className?: string }) {
  return <div aria-hidden className={clsx('animate-pulse rounded-lg bg-surface-2', className)} />
}

export function LoadingCard({ rows = 3, message }: { rows?: number; message?: string }) {
  return (
    <Card className="p-5" aria-busy="true" aria-label={message ?? 'Loading'}>
      <Skeleton className="h-4 w-32" />
      <div className="mt-5 space-y-3">
        {Array.from({ length: rows }, (_, i) => (
          <Skeleton key={i} className={clsx('h-3.5', i === rows - 1 && 'w-2/3')} />
        ))}
      </div>
      {message && <p className="mt-4 text-xs text-fg-subtle">{message}</p>}
    </Card>
  )
}

export function EmptyState({ icon: Icon, title, description, action, tint = 'lavender', art }: { icon: LucideIcon; title: string; description: string; action?: ReactNode; tint?: Tint; art?: ReactNode }) {
  return (
    <div className="flex flex-col items-center justify-center px-6 py-12 text-center">
      {art ?? <IconTile icon={Icon} tint={tint} size="lg" className="mb-4 rotate-[-4deg]" />}
      <h2 className="mt-1 font-display text-base font-bold text-fg">{title}</h2>
      <p className="mt-1 max-w-sm text-sm text-fg-subtle">{description}</p>
      {action && <div className="mt-5">{action}</div>}
    </div>
  )
}

export function ErrorState({ title = 'Something went wrong', description, onRetry }: { title?: string; description: string; onRetry?: () => void }) {
  return (
    <div role="alert" className="flex flex-col items-center justify-center px-6 py-12 text-center">
      <div className="mb-4 flex size-12 items-center justify-center rounded-2xl bg-danger-soft">
        <AlertTriangle className="size-6 text-danger" aria-hidden />
      </div>
      <h2 className="font-display text-base font-bold text-fg">{title}</h2>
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
  'h-10 rounded-control border border-border-strong bg-surface px-3.5 text-sm text-fg placeholder:text-fg-faint transition-[border-color,box-shadow] hover:border-accent/40 focus:border-accent focus:outline-none focus:ring-4 focus:ring-accent/15 disabled:opacity-60 aria-[invalid=true]:border-danger'

export function Field({ label, htmlFor, error, hint, children, className }: { label: string; htmlFor: string; error?: string; hint?: string; children: ReactNode; className?: string }) {
  return (
    <div className={clsx('min-w-0', className)}>
      <label htmlFor={htmlFor} className="mb-1.5 block text-xs font-semibold text-fg-muted">
        {label}
      </label>
      {children}
      {error ? (
        <p id={`${htmlFor}-error`} className="mt-1 text-2xs font-medium text-danger">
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
  return <textarea className={clsx(control(className), 'h-auto py-2.5', !/(^|\s)min-h-/.test(className ?? '') && 'min-h-20')} {...rest} />
}

/** Page heading: a tinted tile for the area, a friendly title and a one-line description. */
export function PageHeader({ title, description, icon: Icon, actions, tint = 'lavender', aside }: { title: string; description?: string; icon?: LucideIcon; actions?: ReactNode; tint?: Tint; aside?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-4">
      <div className="flex items-center gap-4">
        {Icon && <IconTile icon={Icon} tint={tint} size="lg" />}
        <div>
          <h1 className="font-display text-[26px] leading-tight font-extrabold text-fg sm:text-[30px]">{title}</h1>
          {description && <p className="mt-0.5 text-sm text-fg-subtle">{description}</p>}
        </div>
        {aside}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}

export function InlineAlert({ tone = 'danger', children }: { tone?: 'danger' | 'success' | 'warning' | 'accent'; children: ReactNode }) {
  const c = { danger: 'bg-danger-soft text-danger', success: 'bg-success-soft text-success', warning: 'bg-warning-soft text-warning', accent: 'bg-accent-soft text-accent' }
  return (
    <div role={tone === 'danger' ? 'alert' : 'status'} className={clsx('rounded-control px-3.5 py-2.5 text-xs font-medium', c[tone])}>
      {children}
    </div>
  )
}
