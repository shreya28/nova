import { Construction } from 'lucide-react'
import { Link } from 'react-router'
import type { NavItem } from '../../app/navigation'
import { Badge, Card, EmptyState, ErrorState } from '../../components/ui/primitives'

/** Honest placeholder for modules that are not built yet: says what it will do and when. */
export function ModulePage({ item }: { item: NavItem }) {
  const Icon = item.icon
  return (
    <div className="mx-auto max-w-[1280px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <div className="flex items-center gap-3">
        <span className="flex size-9 items-center justify-center rounded-lg border border-border bg-surface shadow-card">
          <Icon className="size-[18px] text-fg-muted" aria-hidden />
        </span>
        <div>
          <h1 className="flex items-center gap-2 text-xl font-semibold tracking-tight">
            {item.label}
            <Badge>In development</Badge>
          </h1>
          <p className="text-[13px] text-fg-subtle">{item.description}</p>
        </div>
      </div>
      <Card className="mt-6">
        <EmptyState
          icon={Construction}
          title={`${item.label} is being built`}
          description={`This module is scheduled for Phase ${item.phase} of the NOVA roadmap. Nothing here uses or stores your data yet.`}
          action={
            <Link to="/" className="text-[13px] font-medium text-accent hover:underline">
              Back to Overview
            </Link>
          }
        />
      </Card>
    </div>
  )
}

export function RouteError() {
  return (
    <div className="mx-auto max-w-xl px-4 py-16">
      <ErrorState description="This page failed to load. Reloading usually fixes it." onRetry={() => window.location.reload()} />
    </div>
  )
}

export function NotFoundPage() {
  return (
    <div className="mx-auto max-w-xl px-4 py-16">
      <Card>
        <EmptyState
          icon={Construction}
          title="Page not found"
          description="That page doesn't exist. Check the address or use search (Ctrl K)."
          action={
            <Link to="/" className="text-[13px] font-medium text-accent hover:underline">
              Go to Overview
            </Link>
          }
        />
      </Card>
    </div>
  )
}
