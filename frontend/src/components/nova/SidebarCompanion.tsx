import { Link } from 'react-router'
import { Nova } from './Nova'
import { useNova } from './nova-context'

/** A small Nova at the foot of the sidebar that says what it's actually doing, or offers to help. */
export function SidebarCompanion({ onNavigate }: { onNavigate: () => void }) {
  const { mood, status } = useNova()
  return (
    <Link to="/assistant" onClick={onNavigate} className="group flex items-center gap-2 rounded-2xl bg-pink/70 p-2.5 pr-3 transition-colors hover:bg-pink" aria-label={`Chat with NOVA. ${status ?? 'Need a hand? Ask me anything.'}`}>
      <Nova mood={mood} size={46} decorative />
      <p className="min-w-0 font-display text-xs leading-snug font-bold text-pink-ink">{status ?? 'Need a hand? Ask me anything.'}</p>
    </Link>
  )
}
