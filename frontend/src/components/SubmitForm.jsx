import { useEffect, useState } from 'react'
import { api } from '../api/client'

const defaultPayload = `{
  "durationMs": 800,
  "failUntilAttempt": 0,
  "forceFail": false,
  "message": "done"
}`

export default function SubmitForm({ onSubmitted }) {
  const [workers, setWorkers] = useState([])
  const [error, setError] = useState('')
  const [ok, setOk] = useState('')
  const [form, setForm] = useState({
    name: 'demo-job',
    priority: 'P1',
    scheduleType: 'ONCE',
    cronExpression: '0/30 * * * * *',
    scheduleStartAt: '',
    scheduleEndAt: '',
    maxRuns: 10,
    scheduledAt: '',
    workerId: '',
    maxRetries: 3,
    timeoutMs: 5000,
    queueWaitTimeoutMs: 60000,
    idempotencyKey: '',
    payloadText: defaultPayload
  })

  useEffect(() => {
    api.getWorkers().then(setWorkers).catch(() => setWorkers([]))
  }, [])

  function setField(key, value) {
    setForm((f) => ({ ...f, [key]: value }))
  }

  async function onSubmit(e) {
    e.preventDefault()
    setError('')
    setOk('')
    let payload
    try {
      payload = JSON.parse(form.payloadText)
    } catch {
      setError('Payload must be valid JSON')
      return
    }

    const body = {
      name: form.name,
      priority: form.priority,
      scheduleType: form.scheduleType,
      maxRetries: Number(form.maxRetries),
      timeoutMs: Number(form.timeoutMs),
      queueWaitTimeoutMs: Number(form.queueWaitTimeoutMs),
      payload
    }

    if (form.workerId) body.workerId = form.workerId
    if (form.idempotencyKey) body.idempotencyKey = form.idempotencyKey

    if (form.scheduleType === 'CRON') {
      body.cronExpression = form.cronExpression
      body.maxRuns = Number(form.maxRuns)
      if (form.scheduleStartAt) body.scheduleStartAt = new Date(form.scheduleStartAt).toISOString()
      if (!form.scheduleEndAt) {
        setError('scheduleEndAt is required for CRON')
        return
      }
      body.scheduleEndAt = new Date(form.scheduleEndAt).toISOString()
    }
    if (form.scheduleType === 'SCHEDULED') {
      if (!form.scheduledAt) {
        setError('scheduledAt is required for SCHEDULED')
        return
      }
      body.scheduledAt = new Date(form.scheduledAt).toISOString()
    }

    try {
      const res = await api.submitJob(body)
      setOk(JSON.stringify(res, null, 2))
      onSubmitted?.({ definitionId: res.definitionId || res.jobId, runId: res.runId })
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <form className="panel stack" onSubmit={onSubmit}>
      <div className="grid">
        <label>Name
          <input value={form.name} onChange={(e) => setField('name', e.target.value)} required />
        </label>
        <label>Priority
          <select value={form.priority} onChange={(e) => setField('priority', e.target.value)}>
            <option>P1</option>
            <option>P2</option>
            <option>P3</option>
          </select>
        </label>
        <label>Schedule type
          <select value={form.scheduleType} onChange={(e) => setField('scheduleType', e.target.value)}>
            <option value="ONCE">ONCE</option>
            <option value="SCHEDULED">SCHEDULED</option>
            <option value="CRON">CRON</option>
          </select>
        </label>
        <label>Worker affinity
          <select value={form.workerId} onChange={(e) => setField('workerId', e.target.value)}>
            <option value="">Any idle worker</option>
            {workers.map((w) => (
              <option key={w.id} value={w.id}>{w.id}</option>
            ))}
          </select>
        </label>
        <label>Max retries
          <input type="number" min="0" value={form.maxRetries} onChange={(e) => setField('maxRetries', e.target.value)} />
        </label>
        <label>Timeout per attempt (ms)
          <input type="number" min="100" value={form.timeoutMs} onChange={(e) => setField('timeoutMs', e.target.value)} />
        </label>
        <label>Queue wait timeout (ms)
          <input type="number" min="1000" value={form.queueWaitTimeoutMs} onChange={(e) => setField('queueWaitTimeoutMs', e.target.value)} />
        </label>
        <label>Idempotency key
          <input value={form.idempotencyKey} onChange={(e) => setField('idempotencyKey', e.target.value)} placeholder="optional" />
        </label>
      </div>

      {form.scheduleType === 'SCHEDULED' && (
        <label>Scheduled at
          <input type="datetime-local" value={form.scheduledAt} onChange={(e) => setField('scheduledAt', e.target.value)} />
        </label>
      )}

      {form.scheduleType === 'CRON' && (
        <div className="grid">
          <label>Cron expression (Spring 6-field)
            <input value={form.cronExpression} onChange={(e) => setField('cronExpression', e.target.value)} />
          </label>
          <label>Max runs
            <input type="number" min="1" value={form.maxRuns} onChange={(e) => setField('maxRuns', e.target.value)} />
          </label>
          <label>Schedule start (optional)
            <input type="datetime-local" value={form.scheduleStartAt} onChange={(e) => setField('scheduleStartAt', e.target.value)} />
          </label>
          <label>Schedule end (required)
            <input type="datetime-local" value={form.scheduleEndAt} onChange={(e) => setField('scheduleEndAt', e.target.value)} required />
          </label>
        </div>
      )}

      <label>Payload JSON
        <textarea value={form.payloadText} onChange={(e) => setField('payloadText', e.target.value)} />
      </label>

      <div className="actions">
        <button className="primary" type="submit">Submit job</button>
      </div>
      {error && <div className="msg error">{error}</div>}
      {ok && <div className="msg ok">{ok}</div>}
    </form>
  )
}
