/** Tints: each area of life has a pastel and an ink colour. */
export type Tint = 'lavender' | 'pink' | 'butter' | 'mint' | 'sky' | 'peach'

export const tintClasses: Record<Tint, { bg: string; ink: string; ring: string }> = {
  lavender: { bg: 'bg-lavender', ink: 'text-lavender-ink', ring: 'ring-lavender-ink/20' },
  pink: { bg: 'bg-pink', ink: 'text-pink-ink', ring: 'ring-pink-ink/20' },
  butter: { bg: 'bg-butter', ink: 'text-butter-ink', ring: 'ring-butter-ink/20' },
  mint: { bg: 'bg-mint', ink: 'text-mint-ink', ring: 'ring-mint-ink/20' },
  sky: { bg: 'bg-sky', ink: 'text-sky-ink', ring: 'ring-sky-ink/20' },
  peach: { bg: 'bg-peach', ink: 'text-peach-ink', ring: 'ring-peach-ink/20' },
}

