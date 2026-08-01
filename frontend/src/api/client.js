const API_BASE = import.meta.env.VITE_API_BASE || ''

async function request(path, options = {}) {
  const res = await fetch(`${API_BASE}${path}`, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options
  })
  if (!res.ok) {
    let detail = res.statusText
    try {
      const body = await res.json()
      detail = body.message || body.detail || JSON.stringify(body)
    } catch {
      try {
        detail = await res.text()
      } catch {
        /* ignore */
      }
    }
    throw new Error(detail || `HTTP ${res.status}`)
  }
  if (res.status === 204) return null
  return res.json()
}

export const api = {
  submitJob: (body) => request('/api/v1/jobs', { method: 'POST', body: JSON.stringify(body) }),
  getRun: (id) => request(`/api/v1/jobs/${id}`),
  getRunLogs: (id) => request(`/api/v1/jobs/${id}/logs`),
  getDefinition: (id) => request(`/api/v1/definitions/${id}`),
  getDefinitionRuns: (id) => request(`/api/v1/definitions/${id}/runs`),
  getDefinitionLogs: (id, runId) =>
    request(`/api/v1/definitions/${id}/logs${runId ? `?runId=${runId}` : ''}`),
  getQueues: () => request('/api/v1/queues'),
  getWorkers: () => request('/api/v1/workers'),
  removeFromQueue: (queueName, jobIds) =>
    request(`/api/v1/queues/${queueName}/jobs`, {
      method: 'DELETE',
      body: JSON.stringify({ jobIds })
    })
}
