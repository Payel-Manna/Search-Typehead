const BASE = ''

async function request(path, options) {
  const res = await fetch(`${BASE}${path}`, options)
  if (!res.ok) {
    const body = await res.json().catch(() => null)
    throw new Error(body?.message || `Request failed (${res.status})`)
  }
  return res.json()
}

export function fetchSuggestions(prefix, signal) {
  return request(`/suggest?q=${encodeURIComponent(prefix)}`, { signal })
}

export function fetchTrending(signal) {
  return request('/trending', { signal })
}

export function submitSearch(query) {
  return request('/search', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ query }),
  })
}
