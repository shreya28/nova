import { Heart } from 'lucide-react'
import { Button, Card, CardHeader } from '../../components/ui/primitives'
import { PersonalisationFields } from './PersonalisationFields'
import { useOnboarding } from './prefs'

/** Settings card: interests, communication style, and the guided tour. */
export function PersonalisationCard() {
  const { prefs, setPrefs, startTour } = useOnboarding()
  return (
    <Card>
      <CardHeader title="Make NOVA yours" tint="pink" icon={Heart} description="Saved on this device only." action={<Button size="sm" onClick={startTour}>Take the tour</Button>} />
      <div className="px-5 pb-5">
        <PersonalisationFields prefs={prefs} onChange={setPrefs} />
      </div>
    </Card>
  )
}
