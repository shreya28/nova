// Apply theme before first paint to avoid a light flash in dark mode.
// A separate file (not inline) so the production Content-Security-Policy can stay script-src 'self'.
try {
  var p = localStorage.getItem('nova.theme') || 'system'
  var dark = p === 'dark' || (p === 'system' && matchMedia('(prefers-color-scheme: dark)').matches)
  if (dark) document.documentElement.classList.add('dark')
} catch (e) {}
