const listeners = new Set()
let items = []
let nextId = 0

export function subscribeToasts(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function getToasts() { return items }

function publish() { listeners.forEach((listener) => listener()) }

export function dismissToast(id) {
  if (!items.some((item) => item.id === id && !item.closing)) return
  items = items.map((item) => item.id === id ? { ...item, closing: true } : item)
  publish()
  window.setTimeout(() => {
    items = items.filter((item) => item.id !== id)
    publish()
  }, 250)
}

export function showToast(message, type = 'info') {
  const text = String(message || '').trim()
  if (!text) return
  // A shared error can appear in both a dialog and its parent, including StrictMode.
  if (items.some((item) => item.message === text && item.type === type)) return
  const id = ++nextId
  items = [...items, { id, message: text, type }]
  publish()
  window.setTimeout(() => dismissToast(id), 3000)
}
