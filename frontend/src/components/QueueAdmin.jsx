import { useEffect, useState } from 'react'
import { api } from '../api/client'

export default function QueueAdmin({ onSelectRun }) {
  const [data, setData] = useState({ queues: [], workers: [] })
  const [selected, setSelected] = useState({})
  const [error, setError] = useState('')
  const [info, setInfo] = useState('')

  useEffect(() => {
    let cancelled = false
    async function refresh() {
      try {
        const q = await api.getQueues()
        if (!cancelled) {
          setData(q)
          setError('')
        }
      } catch (err) {
        if (!cancelled) setError(err.message)
      }
    }
    refresh()
    const t = setInterval(refresh, 1500)
    return () => {
      cancelled = true
      clearInterval(t)
    }
  }, [])

  function toggle(queueName, jobId) {
    setSelected((prev) => {
      const key = `${queueName}:${jobId}`
      const next = { ...prev }
      if (next[key]) delete next[key]
      else next[key] = { queueName, jobId }
      return next
    })
  }

  async function removeSelected(queueName) {
    const jobIds = Object.values(selected)
      .filter((s) => s.queueName === queueName)
      .map((s) => s.jobId)
    if (jobIds.length === 0) return
    try {
      const res = await api.removeFromQueue(queueName, jobIds)
      setInfo(JSON.stringify(res, null, 2))
      setSelected((prev) => {
        const next = { ...prev }
        jobIds.forEach((id) => delete next[`${queueName}:${id}`])
        return next
      })
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <div className="stack">
      <div className="panel">
        <h3>Workers</h3>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          {(data.workers || []).map((w) => (
            <span key={w.id} className={`badge ${w.idle ? 'ok' : 'warn'}`}>
              {w.id}: {w.idle ? 'idle' : 'busy'}
            </span>
          ))}
        </div>
      </div>

      <div className="queue-grid">
        {(data.queues || []).map((q) => (
          <div className="panel queue-card" key={q.name}>
            <h3>{q.name} <span className="badge">depth {q.depth}</span></h3>
            <table>
              <thead>
                <tr>
                  <th></th>
                  <th>Job</th>
                  <th>Meta</th>
                </tr>
              </thead>
              <tbody>
                {(q.jobs || []).map((j) => (
                  <tr key={j.jobId}>
                    <td>
                      <input
                        type="checkbox"
                        checked={Boolean(selected[`${q.name}:${j.jobId}`])}
                        onChange={() => toggle(q.name, j.jobId)}
                      />
                    </td>
                    <td>
                      <button
                        className="ghost"
                        type="button"
                        title={j.jobId}
                        onClick={() => onSelectRun?.(j.jobId)}
                      >
                        <span className="mono">{j.jobId}</span>
                      </button>
                    </td>
                    <td className="mono">
                      {j.workerId ? `worker=${j.workerId}` : ''}
                      {j.currentError ? ` ${j.currentError}` : ''}
                      {j.nextRunnableAt ? ` @ ${j.nextRunnableAt}` : ''}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <div className="actions">
              <button className="danger" type="button" onClick={() => removeSelected(q.name)}>
                Remove selected
              </button>
            </div>
          </div>
        ))}
      </div>

      {error && <div className="msg error">{error}</div>}
      {info && <div className="msg ok">{info}</div>}
    </div>
  )
}
