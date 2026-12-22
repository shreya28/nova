/** All time zones the browser knows, with the current one guaranteed to be first or present. */
export function timezones(current: string): string[] {
  try {
    const all = (Intl as unknown as { supportedValuesOf?: (k: string) => string[] }).supportedValuesOf?.('timeZone') ?? []
    return all.includes(current) ? all : [current, ...all]
  } catch {
    return [current]
  }
}
