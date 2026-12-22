import { Map } from 'lucide-react'
import { useOnboarding } from './prefs'

/** Account-menu entry that restarts the guided tour. */
export function TourMenuItem({ onDone }: { onDone: () => void }) {
  const { startTour } = useOnboarding()
  return (
    <button
      type="button"
      onClick={() => {
        onDone()
        startTour()
      }}
      className="flex w-full items-center gap-2.5 rounded-xl px-3 py-2 text-sm text-fg hover:bg-surface-hover"
    >
      <Map className="size-4 text-fg-subtle" aria-hidden />
      Take the tour
    </button>
  )
}
