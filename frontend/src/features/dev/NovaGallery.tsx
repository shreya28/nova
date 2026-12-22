import { Nova } from '../../components/nova/Nova'
import { moodLabel, type NovaMood } from '../../components/nova/moods'

/** Dev-only preview of every companion mood (route /_nova, only in `vite` dev mode). */
export function NovaGallery() {
  const moods = Object.keys(moodLabel) as NovaMood[]
  return (
    <div className="grid grid-cols-3 gap-6 p-8">
      {moods.map((m) => (
        <div key={m} className="flex flex-col items-center gap-2 rounded-card border border-border bg-surface p-6">
          <Nova mood={m} size={120} />
          <p className="font-display font-bold">{m}</p>
        </div>
      ))}
    </div>
  )
}
