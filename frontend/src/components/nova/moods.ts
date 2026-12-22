/** Nova's moods. Each is a real UI state chosen from app data; Nova never pretends to work. */
export type NovaMood = 'happy' | 'thinking' | 'working' | 'excited' | 'sleepy' | 'confused' | 'supportive' | 'proud' | 'error'

export const moodLabel: Record<NovaMood, string> = {
  happy: 'happy',
  thinking: 'thinking',
  working: 'working on something',
  excited: 'excited',
  sleepy: 'sleepy',
  confused: 'a little confused',
  supportive: 'here to help',
  proud: 'proud of you',
  error: 'worried something went wrong',
}
